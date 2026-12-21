const $ = id => document.getElementById(id)
let audio = document.querySelector('audio')
const message = text => $('statusText').textContent = text
let local = [], drive = [], current, token, expiry
const visible = () => [...drive,...local].filter(song => song.name.toLowerCase().includes($('search').value.toLowerCase()))
function render(){
  const songs = visible()
  $('clear').hidden = !local.length
  $('count').textContent = songs.length
  $('list').replaceChildren()
  if (!songs.length && $('search').value) $('list').textContent = 'No matching songs'
  songs.forEach((song,i)=>{
    const row = document.createElement('article')
    const button = document.createElement('button')
    button.textContent = (current === song ? '♫  ' : '▷  ') + song.name
    if(current === song) button.className='active'
    button.onclick = () => play(song)
    const source = document.createElement('span')
    source.textContent = song.id ? 'Drive' : 'Device'
    row.append(document.createTextNode(String(i+1).padStart(2,'0')),button,source)
    $('list').append(row)
  })
}
const media = navigator.mediaSession
let sequence = 0, localURL = null
const reconnect = () => message('Reconnect Google Drive to continue.')
function validToken(){
  return token && Date.now() < expiry
}
function updateMedia(){
  if(!media) return
  if('MediaMetadata' in window) media.metadata = current ? new MediaMetadata({
    title: current.name, artist: 'Muzi', album: current.id ? 'Google Drive' : 'Device',
    artwork: [{src:'icon.svg',sizes:'any',type:'image/svg+xml'}]
  }) : null
  media.playbackState = !current ? 'none' : audio.paused ? 'paused' : 'playing'
}
function resetAudio(){
  ++sequence
  const old = audio
  // A queued error belongs to the old element even if the same song is reselected.
  old.onended = old.onerror = old.onplay = old.onpause = null
  old.pause()
  old.removeAttribute('src')
  old.load()
  if(localURL){
    URL.revokeObjectURL(localURL)
    localURL = null
  }
  audio = old.cloneNode(false)
  audio.volume = old.volume
  audio.muted = old.muted
  old.replaceWith(audio)
  current = null
  $('titleText').textContent = 'Nothing playing'
  updateMedia()
}
function failPlayback(seq){
  if(seq !== sequence) return
  if(current?.id && !validToken()) return reconnect()
  message('Playback failed. Check the audio format and Drive access.')
}
function resume(){
  if(!current) return step(1)
  if(current.id && !validToken()) return reconnect()
  const seq = sequence
  audio.play().catch(e=>{
    if(seq !== sequence || e.name === 'AbortError') return
    if(e.name === 'NotAllowedError') message('Press play to start the song.')
    else failPlayback(seq)
  })
}
function play(song){
  if(!song) return
  if(song.id && !validToken()) return reconnect()
  resetAudio()
  const seq = sequence
  current = song
  message('')
  $('titleText').textContent = song.name
  audio.onended = ()=>{ if(seq === sequence) step(1) }
  audio.onerror = ()=>failPlayback(seq)
  audio.onplay = audio.onpause = ()=>{ if(seq === sequence) updateMedia() }
  if(song.file){
    localURL = URL.createObjectURL(song.file)
    audio.src = localURL
  }else audio.src = 'stream/'+encodeURIComponent(song.id)+'?seq='+seq
  updateMedia()
  resume()
  render()
}
function step(delta){
  const songs = visible(), i = songs.indexOf(current)
  play(songs[i<0 ? 0 : (i+delta+songs.length)%songs.length])
}
if(media){
  const actions = {play:resume, pause:()=>audio.pause(), previoustrack:()=>step(-1), nexttrack:()=>step(1)}
  for(const [action,handler] of Object.entries(actions)){
    try{media.setActionHandler(action,handler)}catch{/* Some browsers support only play and pause. */}
  }
}
$('prev').onclick=()=>step(-1)
$('next').onclick=()=>step(1)
$('search').oninput=render
$('add').onclick=()=>$('files').click()
$('files').onchange=e=>{
  for(const file of e.target.files) local.push({name:file.name,file})
  e.target.value=''
  $('search').value=''
  render()
}
function clearLocal(){
  if(current?.file) resetAudio()
  local=[]
  render()
}
$('clear').onclick=clearLocal
window.addEventListener('pagehide',e=>{
  if(!e.persisted) clearLocal()
})
$('originText').textContent=location.origin
$('client').value=localStorage.getItem('muziClient')||''
$('save').onclick=()=>{
  const id=$('client').value.trim()
  if(!/^[\w-]+\.apps\.googleusercontent\.com$/.test(id)) return message('Enter a valid Web client ID.')
  localStorage.setItem('muziClient',id)
  $('settings').open=false
  message('Saved. Connect Google Drive to load songs.')
}
let authVersion = 0
function expireDrive(){
  token = null
  expiry = 0
  ++authVersion
  $('connect').textContent = 'Reconnect Drive'
  reconnect()
}
if(navigator.serviceWorker){
  navigator.serviceWorker.register('./sw.js').catch(()=>message('Streaming requires HTTPS or localhost.'))
  navigator.serviceWorker.onmessage=e=>{
    if(!e.source || e.source!==navigator.serviceWorker.controller || !e.data) return
    const {type,id,seq,version}=e.data
    const active = !!current?.id && current.id===id && String(sequence)===seq
    if(type==='drive-unauthorized'){
      if(active && version===authVersion) expireDrive()
    }else if(type==='drive-token' && e.ports[0]){
      e.ports[0].postMessage({token:active && validToken()?token:null,version:authVersion})
      if(active && !validToken()) expireDrive()
    }
  }
}
async function loadDrive(result){
  if(!result.access_token) return message('Drive access was not granted.')
  if(current?.id) resetAudio()
  ++authVersion
  token=result.access_token
  expiry = Date.now() + (Number(result.expires_in) - 120) * 1000
  if(!Number.isFinite(expiry) || !validToken()) return expireDrive()
  const session=token, songs=[]
  $('leave').hidden=false
  $('connect').textContent='Reconnect Drive'
  message('Finding audio files…')
  let page
  try{
    do {
      const params=new URLSearchParams({q:"trashed = false and mimeType contains 'audio/'",fields:'nextPageToken,files(id,name)',pageSize:1000,orderBy:'name'})
      if(page) params.set('pageToken',page)
      const response=await fetch('https://www.googleapis.com/drive/v3/files?'+params,{headers:{Authorization:'Bearer '+session}})
      if(session!==token) return
      if(response.status===401) return expireDrive()
      if(!response.ok) throw Error()
      const data=await response.json()
      if(token!==session) return
      songs.push(...(data.files||[]))
      page=data.nextPageToken
    }while(page)
    drive=songs
    $('search').value=''
    render()
    message(drive.length+' audio files found in Google Drive.')
  }catch{if(session===token) message('Could not load Drive. Check API settings and reconnect.')}
}
$('connect').onclick=()=>{
  const client_id=localStorage.getItem('muziClient')
  if(!client_id){
    $('settings').open=true
    $('client').focus()
    return message('Add your Google Web client ID in Drive setup first.')
  }
  if(!navigator.serviceWorker?.controller) return message('Use HTTPS or localhost and reload the page.')
  if(!window.google?.accounts) return message('Google sign-in unavailable. Check your connection.')
  google.accounts.oauth2.initTokenClient({client_id,scope:'https://www.googleapis.com/auth/drive.readonly',callback:loadDrive,error_callback:()=>message('Sign-in closed. Try again.')}).requestAccessToken()
}
$('leave').onclick=()=>{
  if(current?.id) resetAudio()
  ++authVersion
  token=null
  drive=[]
  $('leave').hidden=true
  $('connect').textContent='Connect Google Drive'
  message('Disconnected from Drive.')
  render()
}
