const $ = id => document.getElementById(id)
const audio = document.querySelector('audio')
const message = text => $('statusText').textContent = text
let local = [], drive = [], current, token, expiry
const visible = () => [...drive,...local].filter(song => song.name.toLowerCase().includes($('search').value.toLowerCase()))
function render(){
  const songs = visible()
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
function play(song){
  if(!song) return
  if(song.id && (!token || Date.now() >= expiry)) return message('Reconnect Google Drive to continue.')
  message('')
  current = song
  $('titleText').textContent = song.name
  audio.src = song.url || 'stream/'+song.id
  audio.play().catch(e=>{if(e.name!=='AbortError') message('Press play or check the audio format and Drive access.')})
  render()
}
function step(delta){
  const songs = visible(), i = songs.indexOf(current)
  play(songs[i<0 ? 0 : (i+delta+songs.length)%songs.length])
}
$('prev').onclick=()=>step(-1)
$('next').onclick=audio.onended=()=>step(1)
audio.onerror=()=>message('Playback failed. Check file format or reconnect Drive.')
$('search').oninput=render
$('add').onclick=()=>$('files').click()
$('files').onchange=e=>{
  for(const f of e.target.files) local.push({name:f.name,url:URL.createObjectURL(f)})
  e.target.value=''
  $('search').value=''
  render()
}
$('originText').textContent=location.origin
$('client').value=localStorage.getItem('muziClient')||''
$('save').onclick=()=>{
  const id=$('client').value.trim()
  if(!/^[\w-]+\.apps\.googleusercontent\.com$/.test(id)) return message('Enter a valid Web client ID.')
  localStorage.setItem('muziClient',id)
  $('settings').open=false
  message('Saved. Connect Google Drive to load songs.')
}
if(navigator.serviceWorker){
  navigator.serviceWorker.register('./sw.js').catch(()=>message('Streaming requires HTTPS or localhost.'))
  navigator.serviceWorker.onmessage=e=>{
    if(e.source===navigator.serviceWorker.controller && current?.id && current.id===e.data.id && Date.now()<expiry) e.ports[0].postMessage(token)
  }
}
async function loadDrive(result){
  if(!result.access_token) return message('Drive access was not granted.')
  token=result.access_token
  expiry=Date.now()+Number(result.expires_in)*1000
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
  if(current?.id){
    audio.removeAttribute('src')
    audio.load()
    current=null
    $('titleText').textContent='Nothing playing'
  }
  token=null
  drive=[]
  $('leave').hidden=true
  $('connect').textContent='Connect Google Drive'
  message('Disconnected from Drive.')
  render()
}
