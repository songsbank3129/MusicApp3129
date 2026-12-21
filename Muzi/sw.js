self.addEventListener('install', event => event.waitUntil(self.skipWaiting()))
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))
self.addEventListener('fetch', event => {
  const path = new URL(event.request.url)
  const base = self.registration.scope + 'stream/'
  if (!path.href.startsWith(base)) return
  const id = (path.origin + path.pathname).slice(base.length)
  const seq = path.searchParams.get('seq')
  if (!/^[\w-]+$/.test(id)) return
  event.respondWith((async () => {
    const page = await self.clients.get(event.clientId)
    if (!page) return Response.error()
    const channel = new MessageChannel()
    const reply = await new Promise(resolve => {
      const timer = setTimeout(() => resolve(null), 4000)
      channel.port1.onmessage = e => { clearTimeout(timer); resolve(e.data) }
      page.postMessage({type:'drive-token',id,seq}, [channel.port2])
    })
    channel.port1.close()
    // An already-open tab may still speak the previous string-only protocol.
    const token = typeof reply === 'string' ? reply : reply?.token
    if (!token) return new Response(null,{status:401})
    const headers = {Authorization:'Bearer ' + token}
    const range = event.request.headers.get('range')
    if (range) headers.Range = range
    const response = await fetch('https://www.googleapis.com/drive/v3/files/'+id+'?alt=media&supportsAllDrives=true',{
      headers, credentials:'omit', cache:'no-store', signal:event.request.signal
    })
    if (response.status === 401 && typeof reply !== 'string') {
      page.postMessage({type:'drive-unauthorized',id,seq,version:reply.version})
      return new Response(null,{status:401})
    }
    return response
  })())
})
