<div align="center">
  <img src="design/min-viewer-icon.svg" width="88" alt="MIN VIEWER 아이콘">
  <h1>MIN VIEWER</h1>
  <p><b>여러 형식의 문서를 읽고 필기하는 Android 문서 뷰어</b></p>
  <p>HWP · HWPX · Word · Excel · CSV · PowerPoint · PDF · Markdown · TXT</p>
  <p><a href="#화면">화면 보기</a> · <a href="#사용-방법">사용 방법</a> · <a href="#주요-기능">주요 기능</a> · <a href="#개발과-빌드">개발과 빌드</a></p>
</div>

MIN VIEWER는 휴대폰과 태블릿에서 문서를 원본 페이지 형태로 읽고 필기하는 앱임. 기기의 파일을 선택하거나 다른 앱에서 전달받아 열 수 있음. PDF·한글·Word·PowerPoint에 필기하고, 원본을 보존한 채 필기 포함 PDF 사본과 편집 가능한 백업을 따로 저장할 수 있음.

전체 기능판은 **v1.1.4-full.2**임. Android 앱 버전은 1.1.4(13)로 기존 일반판과 같음. 문서 형식과 사용 환경에 따른 검증 범위는 [검증 상태와 알려진 제한](#검증-상태와-알려진-제한)을 참고함.

최근 문서에서 **MD**는 .md 및 .markdown 파일을, **TXT**는 .txt 파일을 표시함.

## 설치

- [전체 기능판 v1.1.4-full.2 다운로드](https://github.com/ghminx/MIN-VIEWER/releases/tag/v1.1.4-full.2) — 만 18세 이상 성인용임. Android 10 이상 ARM64 기기에서 사용하며 기존 일반판은 삭제하지 않고 APK를 직접 설치함. 기존 앱과 설치 번호가 같아 자동 업데이트 대상에서 제외될 수 있음.
- [기기 내 AI](docs/AI_ASSISTANT.md)는 Google AICore와 지원 모델이 필요한 선택 기능임. 모델 준비에는 별도 다운로드가 필요할 수 있음. [Google ML Kit GenAI 추가 약관](https://developers.google.com/ml-kit/genai-terms)이 적용되며 임상 진료·의료 조언에 사용할 수 없음. AI가 지원되지 않는 기기에서도 문서 열람이 가능함.
- [AI 미포함 기존 v1.1.4 APK 다운로드](https://github.com/ghminx/MIN-VIEWER/releases/tag/v1.1.4): Android 10 이상, ARM64 기기용임.
- 다운로드한 APK를 기기에서 열어 설치함. 기존 공개 버전과 같은 키로 서명하며 덮어쓰기 업데이트를 지원함. 기본 개발 키로 서명한 디버그 앱은 서명이 다르므로 업데이트할 수 없음.
- 앱 삭제 시 내부에 보관한 사본·필기·최근 기록도 삭제됨. 편집 가능한 필기는 문서 관리의 수동 백업으로 별도 보관할 수 있음.
- PDF 검색과 암호 입력은 Android 15 이상에서 제공함. 기기와 문서별 추가 검증이 필요함.

## 화면

<div align="center">
  <img src="docs/images/home.png" width="240" alt="최근 문서와 파일 열기 버튼이 있는 홈 화면">
  &nbsp;&nbsp;
  <img src="docs/images/document.png" width="240" alt="PDF 문서와 하단 필기 도구 화면">
  <p><b>최근 문서</b> &nbsp;&nbsp;·&nbsp;&nbsp; <b>문서 필기</b></p>
  <img src="docs/images/tablet.png" width="800" alt="왼쪽 페이지 목록과 오른쪽 두쪽 문서가 나란히 표시된 태블릿 화면">
  <p><b>넓은 화면의 페이지 목록과 두쪽 보기</b></p>
</div>

화면은 v1.1 배포용 APK의 Android 에뮬레이터에서 공개·합성 시험 문서를 열어 캡처한 이미지임. 실제 표시 내용은 문서와 화면 크기에 따라 달라질 수 있음.

## 사용할 수 있는 파일

| 형식 | 보기 방식 | 필기 |
| --- | --- | --- |
| **HWP · HWPX** | 한글 문서의 원본 페이지 보기 | 지원 |
| **DOCX** | Word 문서의 페이지 보기 | 지원 |
| **XLSX** | Excel 시트 보기와 시트 이동 | 제외 |
| **MD·Markdown** | 제목·내부 목차 링크·표 자동 줄바꿈·수식·체크박스·구문 강조·코드 복사·원문 전환, 최대 1 MiB | 제외 |
| **TXT** | 일반 텍스트 읽기, 최대 4 MiB | 제외 |
| **CSV** | 행·열 표 보기와 행 번호 이동 | 제외 |
| **PPTX** | PowerPoint 슬라이드와 미리보기 목록 | 지원 |
| **PDF** | PDF 페이지 보기 | 지원 |

DOC·XLS·PPT는 우선 지원 대상이 아니며, 충분한 실문서 호환성 검증 전 상태임. 모든 문서의 표시 일치나 모든 암호 방식의 동작을 보장하지 않음.

## 사용 방법

1. 홈의 **+** 버튼을 눌러 Android 파일 선택 화면에서 문서를 선택함. 파일을 전달하는 다른 앱의 열기·공유 메뉴에서도 MIN VIEWER를 선택할 수 있음.
2. 외부 파일은 먼저 읽기 미리보기로 열림. **문서에 추가**를 선택하면 앱 내부에 사본을 보관하고 필기 등 문서 기능을 사용할 수 있음. 같은 내용이 이미 보관돼 있으면 기존 문서 또는 새 사본을 선택함.
3. PDF·한글·Word는 메뉴에서 **한쪽/두쪽 배치**와 **페이지 넘김/세로 스크롤**을 각각 선택함. 세로 창은 한쪽으로 표시하고 가로 창의 마지막 배치를 기억함. 첫 페이지를 표지로 단독 표시하는 옵션은 기본 꺼짐임.
4. 상단 목록에서 페이지·슬라이드 미리보기를 선택하고, 목록 안에서 검색하거나 페이지 번호로 이동함. 넓은 창에서는 목록을 문서 옆에 펼치고 좁은 창에서는 페이지 선택 후 닫음.
5. 필기 아이콘으로 도구를 펼쳐 펜·형광펜·지우개·올가미·실행 취소/다시 실행을 사용함. 펜 입력과 손가락 이동을 구분하며 손가락 필기를 별도로 켤 수 있음. 펜 버튼을 누르는 동안 지우개로 전환함.
6. 필기는 자동 저장되며 다시 열 때 복원됨. 올가미로 필기 획을 다른 페이지로 이동하거나 길게 눌러 복사·잘라내기·붙여넣기·삭제할 수 있음. 내부 클립보드는 현재 문서 안에서만 사용함.
7. 문서 관리에서 필기 포함 PDF 사본 내보내기와 문서·필기의 수동 백업을 수행하고 설정에서 백업을 복원함. 백업은 자동 저장과 별도의 파일임. 홈에서 보관 문서를 재열고 관리할 수 있으며, 미리보기 중 외부 파일 접근이 만료되면 다시 선택해야 함.

카카오톡·이메일 앱에서 직접 전달하는 경로는 실제 앱과 기기에서 추가 검증이 필요함.

## 주요 기능

- **문서 탐색:** 페이지 이동, 한글·PDF 보기 방식 선택, Excel 시트 전환, PPT 슬라이드 목록 제공.
- **문서 보관:** 읽기 미리보기 후 선택한 문서를 앱 내부에 사본으로 보관하고 내용 기준으로 중복 확인함. 원본당 최대 512MiB까지 보관·복원함.
- **문서 필기:** 펜 색상·굵기, 형광펜, 획 지우개, 올가미 선택·이동·복제·크기 조절, Undo/Redo와 자동 저장·복원 제공.
- **내보내기·백업:** 원본을 보존하는 필기 포함 PDF 출력과 원본·배경·필기 데이터의 수동 백업·복원 제공. 검색 가능한 원본 글자는 PDF 출력에서도 최대한 유지함.
- **발표 모드:** PDF·PPTX의 도구와 시스템 표시줄을 숨긴 전체 화면 보기 제공. 문서 비율을 유지하며 스와이프·가장자리 탭으로 이동함.
- **확대·이동:** 각 형식의 두 손가락 확대·축소 및 문서 영역 이동 제공.
- **문서 검색:** 한글과 Office 검색 제공. PDF 텍스트 검색은 **Android 15(API 35) 이상**에서 제공함.
- **텍스트 선택·복사:** PDF·HWP·HWPX·Word의 읽기 화면에서 본문을 길게 눌러 선택하고 핸들로 범위를 조절한 뒤 복사함. 보관 필기 문서는 읽기 모드로 전환해 사용함. PPT와 이미지 문서의 OCR은 제외함.
- **최근 문서:** 기기에 저장된 최근 문서와 마지막 위치·보기 상태 복원 제공. 기록은 개별 또는 전체 삭제 가능함.
- **암호 문서:** 지원되는 형식에서 기기 내 비밀번호 입력 제공. PDF 암호 입력은 Android 15 이상에서 제공함.
- **화면 설정:** 시스템 설정을 따르는 테마와 라이트·다크 선택 제공. 창 너비에 따라 목록 배치를 조정함.

## 기술 구성

| 구성 | 사용 기술 |
| --- | --- |
| Android 앱 | Kotlin, Android SDK · 최소 Android 10(API 29) |
| PDF | Android `PdfRenderer` |
| 필기 PDF 출력 | PDFBox-Android 2.0.27.0 · AndroidSVG 1.4 |
| HWP · HWPX | 수정된 rhwp 0.9.0의 WebAssembly 빌드 |
| DOCX · XLSX · PPTX | 직접 빌드한 LibreOfficeKit 26.2.6.3 ARM64 엔진 |
| CSV | 앱 내 CSV 파서 · UTF-8 및 CP949 선택 |

문서 처리는 기기에서 수행하며 원본의 내용은 덮어쓰지 않음. Android의 파일 선택과 `content://` 주소를 사용하며, 필요한 엔진에는 앱 내부 임시 파일을 전달함. 필기용 원본 사본·고정 배경·획 데이터는 앱 내부에 보관함. 광고·로그인·문서 업로드와 INTERNET 권한은 없음.
현재 Office 엔진 바이너리는 ARM64용이며 x86_64 에뮬레이터 시험은 바이너리 변환 환경에서 수행함.

## 검증 상태와 알려진 제한

- 텍스트 선택·복사는 휴대폰의 지정 표본에서 확대·회전·두 단·지연 응답 및 클립보드 붙여넣기를 확인함. 한글의 중첩 표·구역 간 선택과 페이지 간 선택은 지원 범위에서 제외하며 구형 Android 및 모든 실문서의 읽기 순서는 추가 검증 대상임. 전체 기능판의 AI 구현·검증 상태는 [기기 내 AI 읽기 도우미](docs/AI_ASSISTANT.md)를 따름.
- Android 에뮬레이터에서 형식별 문서 열기와 탐색·확대·오류 처리를 시험했으며, 일부 기능은 Galaxy Tab S10 Ultra에서도 시험함. 모든 실문서와 기기에서의 동일한 동작을 뜻하지 않음.
- Galaxy Tab S10 Ultra(Android 16)와 API 35 에뮬레이터에서 필기 저장·복원, 올가미 편집, 보기·목록 전환과 확대 중심을 확인함. 실제 손으로 사용하는 S펜 필기감·손바닥 인식과 모든 장시간 부하 조건을 확인한 결과는 아님.
- 암호 문서·구형 DOC/PPT·Excel·CSV는 새 필기 대상에서 제외함. 한글·Word·PowerPoint의 복잡한 표·수식·그림은 문서마다 변환·출력 결과를 확인해야 함.
- PDF·한글·Office의 일부 문서와 페이지를 원본 출력과 비교함. 글꼴, 줄바꿈, 표·그림·차트 등은 문서마다 차이가 발생할 수 있음.
- 일부 한글 테마 차트의 색상이 원본과 다르고, 일부 수식은 글꼴에 따라 대체되거나 기호가 깨질 수 있음.
- 4096바이트 저장 구조의 암호 Excel 표본 1개에서 비밀번호 오류 안내와 열기를 확인함. 다른 파일·암호 방식과 실기기는 추가 검증이 필요함.
- 대형 CSV·Excel의 빠른 탐색은 현재 최적화 범위에서 제외함. 오래된 Word·Excel·PowerPoint 형식의 지원 범위도 확정되지 않음.
- 회전·이동 창·분할 화면의 일부 조합을 시험했으나 모든 폴더블·기기·외부 앱 전달 조합의 검증을 뜻하지 않음.

## 개발과 빌드

프로젝트는 Gradle을 사용함. Android SDK와 JDK 외에도 수정된 한글 엔진 및 LibreOfficeKit ARM64 산출물을 별도로 준비해야 함. 개발 도구와 엔진 바이너리는 저장소에 포함하지 않으므로, 저장소를 내려받은 직후에는 빌드가 완료되지 않음.

새로 클론한 작업 폴더에서 기존 검증 빌드를 이어가려면 아래 엔진 파일 3개를 같은 상대 경로에 복사함. 복사본은 작업 폴더 밖에 따로 보관할 수 있음. 파일이 없으면 저장소의 패치로 다시 빌드하고 `engine-inputs.properties`에 기록된 SHA-256을 확인함.

- `.research/rhwp-patched/rhwp.js`
- `.research/rhwp-patched/rhwp_bg.wasm`
- `.research/office-alternatives/libreoffice-built-arm64-unsigned.apk`

JDK, Android SDK 플랫폼 35와 빌드 도구 35.0.0, Node.js와 npm을 준비함. 아래 명령으로 한글 엔진의 라이선스와 의존성 고지를 준비함. 전체 기능판은 `assembleFull`로 빌드 후 별도 서명함. 일반 디버그는 `assembleDebug`, 개인용 AI 시험 앱은 `assembleAiTrial`로 빌드함. 엔진 재빌드와 SDK 설정은 [Android 빌드·시험 기록](docs/ANDROID_POC.md)을 참고함.

```powershell
npm.cmd install --prefix .research/engine-poc --ignore-scripts --no-audit --no-fund @rhwp/core@0.9.0
Copy-Item .research/engine-poc/node_modules/@rhwp/core/LICENSE .research/rhwp-patched/LICENSE
.\gradlew.bat :app:checkEngineAssets
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleAiTrial
```

개발 빌드에는 공개 배포 서명 키가 필요하지 않음. 기존 설치를 덮어쓰려면 해당 앱과 같은 서명이 필요함. 서명 키를 바꾸는 경우 전체 ZIP을 별도로 저장한 뒤 새 앱에 복원할 수 있음. [프로젝트 설계](docs/DESIGN.md)

## 프로젝트 문서

- [프로젝트 설계](docs/DESIGN.md) — 화면 구조와 기능 범위
- [Android 빌드·시험 기록](docs/ANDROID_POC.md) — 환경 준비, 빌드, 문서별 검증 결과
- [필기 구현·검증 기록](docs/ANNOTATION_PLAN.md) — 도구, 저장·복원, PDF 출력, 백업과 실기기 시험
- [엔진 평가](docs/ENGINE_EVALUATION.md) — 문서 엔진 비교와 측정
- [개발 지침](AGENTS.md) — 구현 및 검증 원칙

MIN VIEWER의 자체 코드는 [MIT 라이선스](LICENSE)를 적용함. LibreOffice·rhwp 등 제3자 코드, 수정된 제3자 파일, 라이브러리와 글꼴은 각각의 원래 라이선스와 고지를 따름. 사용한 엔진과 라이브러리의 고지는 [app/src/main/assets/licenses](app/src/main/assets/licenses)에서 확인할 수 있음.

v1.0.0 베타에 포함된 엔진의 정적 링크 및 제3자 구성 요소에 대한 배포 조건은 [라이선스 검토 기록](docs/RELEASE_LICENSE_REVIEW.md)과 같이 추가 확인이 필요함.
