self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))
self.addEventListener('fetch', event => {
  const path = new URL(event.request.url)
  const base = self.registration.scope + 'stream/'
  if (!path.href.startsWith(base)) return
  const id = path.href.slice(base.length)
  if (!/^[\w-]+$/.test(id)) return
  event.respondWith((async () => {
    const page = await self.clients.get(event.clientId)
    if (!page) return Response.error()
    const channel = new MessageChannel()
    const token = await new Promise(resolve => {
      const timer = setTimeout(() => resolve(null), 4000)
      channel.port1.onmessage = e => { clearTimeout(timer); resolve(e.data) }
      page.postMessage({id}, [channel.port2])
    })
    if (!token) return new Response(null,{status:401})
    const headers = {Authorization:'Bearer ' + token}
    const range = event.request.headers.get('range')
    if (range) headers.Range = range
    return fetch('https://www.googleapis.com/drive/v3/files/'+id+'?alt=media&supportsAllDrives=true',{headers,credentials:'omit',signal:event.request.signal})
  })())
})
