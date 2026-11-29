import assert from 'node:assert/strict';
import {execFileSync, spawn} from 'node:child_process';
import {readFileSync, unlinkSync, writeFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';
import {createDevice, node, box} from './support/android-device.mjs';
import {escapePattern} from './support/document-picker.mjs';

const serial = process.env.MIN_TEST_DEVICE;
assert.ok(serial && process.env.MIN_TEST_PHYSICAL === '1');
const adb = '.research/sdk/platform-tools/adb.exe';
const output = '.research/library-backup';
const source = 'org.minviewer.app.backupqa.source';
const target = 'org.minviewer.app.backupqa.target';
const helper = 'org.minviewer.sender';
const archiveName = 'MIN-VIEWER-전체백업.zip';
const d = createDevice({serial, physical: true, dumpPath: '/sdcard/min-library-backup-qa.xml', attempts: 18});
const {run, wait, tap, screen} = d;
const probeName = pkg => `${pkg}/org.minviewer.app.LibraryBackupProbe`;
const binary = (args, input) => execFileSync(adb, ['-s', serial, ...args], {input, timeout: 30000, maxBuffer: 32 * 1024 * 1024});
const read = (pkg, path) => binary(['exec-out', 'run-as', pkg, 'cat', path]);
function write(pkg, path, bytes) {
    const local = `${output}/transfer.bin`;
    const remote = `/data/local/tmp/min-library-backup-${process.pid}.bin`;
    writeFileSync(local, bytes);
    try {
        run('push', local, remote);
        run('shell', `cat ${remote} | run-as ${pkg} sh -c 'cat > ${path}'`);
        assert.deepEqual(read(pkg, path), bytes, path);
    } finally {
        run('shell', 'rm', '-f', remote);
        unlinkSync(local);
    }
}
const probe = (pkg, action, ...args) => assert.match(run('shell', 'am', 'instrument', '-w', '-e', 'action', action, ...args, probeName(pkg)), /result=LIBRARY_BACKUP_PASS/);
const forceStop = pkg => run('shell', 'am', 'force-stop', pkg);
const launch = pkg => run('shell', 'am', 'start', '-W', '-n', `${pkg}/org.minviewer.app.MainActivity`);
const files = () => run('shell', 'run-as', helper, 'ls', 'files/fault-documents').trim().split(/\s+/).filter(n => /^[a-f0-9-]{36}$/.test(n));
const setMode = mode => write(helper, 'files/fault-mode', Buffer.from(mode));
const knownProviderFiles = new Set();

async function openBackup(action) {
    tap(await wait(/화면 설정/), '화면 설정');
    tap(await wait(/백업[· ]복원/), '백업[· ]복원');
    const xml = await wait(/content-desc="전체 문서 백업"/);
    const button = xml.match(new RegExp(`<node[^>]*class="android.widget.Button"[^>]*content-desc="${action}"[^>]*>`))?.[0];
    assert.ok(button, action);
    tap(button, action);
}

async function selectProvider() {
    let xml = await wait(/documentsui/);
    if (!node(xml, 'MIN test storage')) {
        tap(xml, '(?:Show roots|루트 표시|탐색 창 표시|위치 표시)');
        xml = await wait(/MIN test storage/);
    }
    tap(xml, 'MIN test storage');
    await wait(/(?:title|text|content-desc)="MIN test storage"/);
}

async function save(mode) {
    setMode(mode);
    const before = new Set(files());
    launch(source);
    await openBackup('전체 문서 백업');
    await selectProvider();
    tap(await wait(/(?:저장|SAVE)"/), '(?:저장|SAVE)');
    const xml = await wait(mode === 'full' ? /백업 저장 실패/ : /백업 저장 완료/);
    writeFileSync(`${output}/save-${mode}.xml`, xml);
    if (mode === 'full') assert.match(xml, /일부만 기록된 출력/);
    const created = files().filter(name => !before.has(name));
    assert.equal(created.length, 1);
    knownProviderFiles.add(created[0]);
    const path = `files/fault-documents/${created[0]}`;
    const bytes = read(helper, path);
    if (mode === 'full') {
        assert.equal(bytes.length, 4096);
        assert.match(read(helper, 'files/fault-event').toString(), /ENOSPC offset=4096/);
        run('shell', 'run-as', helper, 'rm', path);
        knownProviderFiles.delete(created[0]);
    }
    return bytes;
}

async function interruptPublication() {
    const child = spawn(adb, ['-s', serial, 'shell', 'am', 'instrument', '-w', '-e', 'action', 'hold', probeName(target)]);
    let result = '';
    child.stdout.on('data', chunk => { result += chunk; });
    const exited = new Promise(resolve => child.on('exit', resolve));
    try {
        let reached = false;
        for (let i = 0; i < 25 && child.exitCode === null; i++) {
            const state = run('shell', 'run-as', target, 'ls', 'files');
            if (state.includes('publication-held')) {
                reached = true;
                break;
            }
            await delay(200);
        }
        assert.ok(reached, `강제 종료 지점 도달 확인 필요. ${result}`);
        assert.match(run('shell', 'run-as', target, 'ls', 'files/pdf-notes'), /^[0-9a-f-]{36}\s*$/);
    } finally {
        forceStop(target);
        await exited;
    }
    launch(target);
    await wait(/existing\.csv 관리/);
    probe(target, 'verify-empty');
    console.log('RESTORE_FORCE_STOP_PASS');
}

const fixtureFormats = ['hwp', 'hwpx', 'docx', 'pptx', 'xlsx'];
run('shell', 'run-as', helper, 'mkdir', '-p', 'files/fault-documents');
let beforeMode;
try {
    run('shell', 'run-as', helper, 'test', '-f', 'files/fault-mode');
    beforeMode = read(helper, 'files/fault-mode');
} catch (error) {
    if (error.status !== 1) throw error;
}
try {
    for (const pkg of [source, target]) {
        assert.match(run('shell', 'pm', 'clear', pkg), /Success/);
        run('shell', 'run-as', pkg, 'mkdir', '-p', 'files');
        for (const format of fixtureFormats) {
            write(pkg, `files/fixture.${format}`, readFileSync(`.research/engine-poc/sample.${format}`));
        }
    }
    probe(source, 'seed');
    probe(target, 'seed-target');
    const incomplete = await save('full');
    probe(source, 'verify-source');
    write(target, 'files/partial.zip', incomplete);
    probe(target, 'reject', '-e', 'archive', 'partial.zip');
    console.log('SAF_ENOSPC_AND_PARTIAL_RESTORE_REJECTION_PASS');

    const complete = await save('normal');
    probe(source, 'verify-source');
    writeFileSync(`${output}/complete.zip`, complete);
    write(target, 'files/complete.zip', complete);
    write(target, 'files/sample.pdf', read(source, 'files/sample.pdf'));
    write(target, 'files/truncated.zip', complete.subarray(0, complete.length - 5));
    probe(target, 'reject', '-e', 'archive', 'truncated.zip');
    await interruptPublication();

    launch(target);
    await openBackup('백업 복원');
    await selectProvider();
    const name = escapePattern(archiveName);
    tap(await wait(new RegExp(`text="${name}"`)), name);
    const restored = await wait(/전체 복원 완료: 7개/);
    writeFileSync(`${output}/restored.xml`, restored);
    tap(restored, '문서 관리 닫기');
    tap(await wait(/문서 이름 검색/), '문서 이름 검색');
    run('shell', 'input', 'text', 'qa.pdf');
    run('shell', 'input', 'keyevent', 'BACK');
    const home = await wait(/qa\.pdf 관리/);
    const button = box(node(home, 'qa\\.pdf 관리'));
    assert.ok(button);
    run('shell', 'input', 'tap', String(button[0] - 60), String((button[1] + button[3]) / 2));
    await wait(/PDF 1쪽/);
    d.capture(output, 'restored-pdf');
    probe(target, 'verify-target');
    console.log('CROSS_SIGNATURE_SAF_RESTORE_PASS formats=7 annotated_formats=5 pages_per_note=2');
} catch (error) {
    try { writeFileSync(`${output}/last-screen.xml`, screen()); } catch {}
    throw error;
} finally {
    if (beforeMode) setMode(beforeMode);
    else run('shell', 'run-as', helper, 'rm', '-f', 'files/fault-mode');
    for (const id of knownProviderFiles) run('shell', 'run-as', helper, 'rm', '-f', `files/fault-documents/${id}`);
    run('shell', 'rm', '-f', '/sdcard/min-library-backup-qa.xml', '/sdcard/min-library-backup-qa.png');
}
