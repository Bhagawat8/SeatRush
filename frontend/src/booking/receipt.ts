import { PDFDocument, rgb } from 'pdf-lib'
import { includedFees, statusLabel, type Order } from './payments'
import { dateLabel, time } from '../catalog'

export async function downloadPDF(doc:PDFDocument, name:string) {
  const bytes = new Uint8Array(await doc.save())
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob([bytes],{type:'application/pdf'}))
  a.download = 'SeatRush-'+name+'.pdf'
  a.click()
  setTimeout(()=>URL.revokeObjectURL(a.href),30000)
}

export async function receipt(order:Order) {
  const doc = await PDFDocument.create()
  const page = doc.addPage([560,660])
  const {fee,gst} = includedFees(order.amount)
  const money = (amount:number) => 'INR ' + (amount / 100).toFixed(2)
  page.drawRectangle({x:0,y:565,width:560,height:95,color:rgb(.28,.15,.72)})
  page.drawText('SeatRush    /    Test payment receipt',{x:36,y:600,size:21,color:rgb(1,1,1)})
  const lines = [order.title, order.venue+', '+order.city, dateLabel(order)+' - '+time(order)+' IST', order.seats,
    'Booking '+order.id,'Payment '+order.paymentId,statusLabel[order.state],
    'Listed price    '+money(order.amount+order.discount),'Discount    '+money(order.discount),
    'Paid    '+money(order.amount),'Includes simulated convenience fee '+money(fee)+' and GST '+money(gst),
    'Test transaction only. No real funds moved.']
  const safe = (text:string) => text
    .replaceAll('₹','INR ')
    .replaceAll('·','-')
    .replaceAll('–','-')
    .replaceAll('—','-')
    .replaceAll('×','x')
    .replaceAll('’',"'")
    .replace(/[^ -~]/g,'')
    .replace(/\s{2,}/g,' ')
    .trim()
  lines.forEach((line,i)=>page.drawText(safe(line),{x:36,y:520-i*42,size:12,maxWidth:480,lineHeight:15}))
  await downloadPDF(doc,'receipt-'+order.id)
}

export async function bundle(pages:string[],id:string) {
  const doc=await PDFDocument.create()
  for(const src of pages) {
    const img=await doc.embedPng(src)
    doc.addPage([450,640]).drawImage(img,{x:0,y:0,width:450,height:640})
  }
  await downloadPDF(doc,'tickets-'+id)
}
