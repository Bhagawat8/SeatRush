function render() {
  const main=document.querySelector('main')
  main.replaceChildren()
  const saved=JSON.parse(sessionStorage.getItem('passes') || '{}')
  for(const [id,order] of Object.entries(saved)){
    if(order.until<=Date.now()){delete saved[id]; continue}
    for(const url of order.pages) {
      if(!url.startsWith('data:image/png;base64,')) continue
      const img=document.createElement('img')
      img.src=url
      img.alt='SeatRush ticket '+id.slice(0,8)
      img.style.width='100%'
      main.appendChild(img)
    }
  }
  sessionStorage.setItem('passes',JSON.stringify(saved))
  if(!main.children.length) main.textContent='No tickets saved in this tab.'
}
render()
document.querySelector('button').onclick=()=>{sessionStorage.removeItem('passes');render()}
