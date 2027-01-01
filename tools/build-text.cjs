const fs=require('fs'), path=require('path')
const modules=path.resolve('.research/text/node_modules')
const dest='app/src/aiTrial/assets/text/'
const result=require(modules+'/esbuild').buildSync({entryPoints:['tools/text-renderer.mjs'],nodePaths:[modules],bundle:true,minify:true,metafile:true,outfile:dest+'vendor.js'})
const libs=new Set(Object.keys(result.metafile.inputs).filter(x=>x.includes('node_modules/')).map(x=>x.split('node_modules/')[1].split('/')[0]))
fs.writeFileSync(dest+'LICENSES.txt',[...libs].map(name=>{
 const dir=modules+'/'+name
 const license=fs.readdirSync(dir).find(f=>f.startsWith('LICENSE'))
 return name+' '+require(dir+'/package.json').version+'\n'+fs.readFileSync(dir+'/'+license,'utf8')
}).join('\n\n'))
