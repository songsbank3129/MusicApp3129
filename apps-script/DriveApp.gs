const FOLDER=PropertiesService.getScriptProperties().getProperty('FOLDER_ID');
const KEY=PropertiesService.getScriptProperties().getProperty('INVITE_KEY');
function check_(key){
 if(!KEY||key!==KEY)throw Error('Invite required');
}
function allowed_(f){
 return !f.isTrashed() && /^audio\//.test(f.getMimeType()) && f.getSize()>0 && f.getSize()<=16*1024*1024;
}
function library(key){
 check_(key);
 const files=DriveApp.getFolderById(FOLDER).getFiles(),songs=[];
 let skipped=0;
 while(files.hasNext()){
  const f=files.next();
  if(allowed_(f))songs.push({id:f.getId(),name:f.getName()});
  else skipped++;
 }
 return {songs:songs.sort((a,b)=>a.name.localeCompare(b.name)),skipped};
}
function audioData(key,id){
 check_(key);
 const f=DriveApp.getFileById(id),parents=f.getParents();
 while(parents.hasNext()){
  if(parents.next().getId()===FOLDER && allowed_(f)){
   return {type:f.getMimeType(),data:Utilities.base64Encode(f.getBlob().getBytes())};
  }
 }
 throw Error('Unavailable');
}
function doGet(e){
 if(!KEY||e.parameter.k!==KEY)return HtmlService.createHtmlOutput('Open the full Muzi invite link.');
 const url=ScriptApp.getService().getUrl()+'?k='+KEY;
 return HtmlService.createHtmlOutput(`<!doctype html><html><head>
<meta name="referrer" content="no-referrer">
<style>
*{box-sizing:border-box}body{margin:auto;max-width:920px;padding:20px;background:#101315;color:#f5f6f7;font:16px system-ui}
header,article,nav{display:flex;align-items:center;justify-content:space-between;gap:8px}
header{margin-bottom:20px;font-size:28px;letter-spacing:-1px}
button,input,a{font:inherit;color:inherit;background:#262b2f;border:0;padding:12px 16px;border-radius:24px;cursor:pointer;font-size:14px}
button:hover{background:#363d42}input{width:50%}section{background:linear-gradient(120deg,#daffa3,#9ce54d);color:#141810;border-radius:24px;padding:26px;position:relative;overflow:hidden}
section:before{content:'';position:absolute;right:-55px;top:-10px;width:230px;height:230px;border-radius:100%;background:radial-gradient(circle,#111 2%,#ff784a 2% 19%,transparent 19%),repeating-radial-gradient(#111 0 2px,#262626 3px 4px)}
section>*{position:relative}small{font-weight:bold;letter-spacing:2px}h1{width:70%;font-size:clamp(24px,4vw,42px);margin:12px 0 20px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
audio{width:100%;display:block}nav{margin-top:20px}p,details{color:#bec5c9;font-size:14px}article{border-bottom:1px solid #31363b}article button{background:none;font-size:16px;text-align:left;overflow-wrap:anywhere}article button:first-child{flex:1}article button:last-child{font-size:24px}i,.on,a{color:#caff76}details{margin:20px 0;line-height:1.6}summary{cursor:pointer}a{display:inline-block;text-decoration:none}
@media(max-width:550px){section:before{right:-165px}body{padding:12px}section{padding:16px}nav{flex-wrap:wrap}input{width:100%;order:3}h1{width:85%}}
</style></head><body>
<header><b><i>♫</i> Muzi</b><button id="refresh">↻ Refresh</button></header>
<section><small>MUZI • DRIVE</small><h1 id="title">Pick a song</h1><audio id="player" controls></audio></section>
<nav><button id="prev">❮ Prev</button><input type="search" id="search" placeholder="Search songs"><button id="likes">♡ Liked</button><button id="next">Next ❯</button></nav>
<p id="status" role="status"></p><div id="list"></div>
<details><summary>Save Muzi on Android or Windows</summary>
<p>Android • Chrome → ⋮ → Add to Home screen → Create shortcut.</p>
<p>Windows • Bookmark this page or download a shortcut. Keep it private. Anyone with it can open Muzi.</p>
<a id="save" download="Muzi.url">Download Windows shortcut</a>
<p>Requires internet. Each song loads before playing. Audio files up to 16 MiB are supported.</p></details>
<script>
const key='${KEY}',link='${url}',el=id=>document.getElementById(id),audio=el('player')
el('save').href=URL.createObjectURL(new Blob(['[InternetShortcut]',String.fromCharCode(13,10),'URL='+link,String.fromCharCode(13,10)],{type:'application/octet-stream'}))
let tracks=[],selected='',only=false,likes=new Set(),seq=0,src=''
try{likes=new Set(JSON.parse(localStorage.muziLikes||'[]'))}catch{}
const say=t=>el('status').textContent=t
function visible(){return tracks.filter(s=>(!only||likes.has(s.id))&&s.name.toLowerCase().includes(el('search').value.trim().toLowerCase()))}
function draw(){
 const list=el('list');list.replaceChildren()
 el('likes').textContent=only?'♥ Liked':'♡ Liked'
 for(const s of visible()){
  const row=document.createElement('article'),b=document.createElement('button'),h=document.createElement('button')
  b.textContent=(selected===s.id?'♫  ':'▷  ')+s.name
  if(selected===s.id)b.className='on'
  b.onclick=()=>play(s)
  h.textContent=likes.has(s.id)?'♥':'♡';h.className='on'
  h.onclick=()=>{if(likes.has(s.id))likes.delete(s.id);else likes.add(s.id)
   try{localStorage.muziLikes=JSON.stringify([...likes])}catch{}draw()}
  row.append(b,h);list.append(row)
 }
 if(!list.childElementCount)list.textContent='No matching songs'
}
function play(s){
 if(!s)return
 const n=++seq;selected=s.id;audio.pause();audio.removeAttribute('src');audio.load()
 if(src)URL.revokeObjectURL(src)
 el('title').textContent=s.name;draw();say('Loading song…')
 google.script.run.withFailureHandler(()=>{if(n===seq)say('Song unavailable. Refresh or try later.')}).withSuccessHandler(result=>{
  if(n!==seq)return
  const raw=atob(result.data),bytes=new Uint8Array(raw.length)
  for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i)
  src=URL.createObjectURL(new Blob([bytes],{type:result.type}))
  audio.src=src;say('Ready')
  audio.play().catch(()=>{if(n===seq)say('Press Play or try another format.')})
 }).audioData(key,s.id)
}
function step(d){const a=visible(),i=a.findIndex(s=>s.id===selected);play(a[i<0?0:(i+d+a.length)%a.length])}
el('prev').onclick=()=>step(-1);el('next').onclick=audio.onended=()=>step(1)
el('likes').onclick=()=>{only=!only;draw()};el('search').oninput=draw
function refresh(){
 say('Loading library…')
 google.script.run.withFailureHandler(()=>say('Cannot load library. Check folder access or try later.')).withSuccessHandler(data=>{
  tracks=data.songs;draw();say(tracks.length+' songs • '+data.skipped+' skipped')
 }).library(key)
}
el('refresh').onclick=refresh;refresh()
</script></body></html>`).setTitle('Muzi').addMetaTag('viewport','width=device-width, initial-scale=1');
}
function myInvite_(){
 const base=ScriptApp.getService().getUrl();
 if(!base)throw Error('Deploy the web app first');
 console.log(base+'?k='+KEY);
}
