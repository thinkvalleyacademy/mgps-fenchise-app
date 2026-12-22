import { jsPDF } from 'jspdf';
import autoTable from 'jspdf-autotable';
import type { ReceiptView } from '../../api';
import { printAccentRgb } from '../../theme';

export const PAYMENT_MODE_LABEL: Record<string, string> = {
  CASH: 'Cash', UPI: 'UPI', ONLINE: 'Bank transfer / card', BANK_TRANSFER: 'Bank transfer', CARD: 'Card', CHEQUE: 'Cheque'
};
export const modeLabel = (m?: string | null) => (m ? PAYMENT_MODE_LABEL[m] ?? m.replace(/_/g, ' ').toLowerCase() : '—');

const MONTHS = ['Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sept', 'Oct', 'Nov', 'Dec', 'Jan', 'Feb', 'Mar'];
/** Session months are numbered from the session start (1 = first month). */
export function periodLabel(from?: number | null, to?: number | null): string | null {
  if (!from && !to) return null;
  const f = from ?? to!, t = to ?? from!;
  return f === t ? `Month ${f}` : `Months ${f}–${t}`;
}
export { MONTHS };

function save(doc: jsPDF, receiptNumber: string) {
  const fileName = `Receipt_${receiptNumber || Date.now()}.pdf`;
  try {
    doc.save(fileName);
  } catch {
    const url = URL.createObjectURL(doc.output('blob'));
    const a = document.createElement('a');
    a.href = url; a.download = fileName;
    document.body.appendChild(a); a.click(); a.remove();
    URL.revokeObjectURL(url);
  }
}

export function drawReceiptHeader(doc: jsPDF, schoolName?: string, logoUrl?: string) {
  if (logoUrl) {
    try { doc.addImage(logoUrl, 20, 12, 24, 24); } catch (err) { console.warn('Unable to draw school logo on receipt', err); }
  }
  const accent = printAccentRgb();
  doc.setFontSize(18);
  doc.setTextColor(...accent);
  doc.text(schoolName || 'MGPS Franchise School', 105, 20, { align: 'center' });
  doc.setTextColor(0, 0, 0);
  doc.setFontSize(12);
  doc.text('Fee Receipt', 105, 30, { align: 'center' });
  doc.setDrawColor(...accent);
  doc.setLineWidth(0.8);
  doc.line(20, 38, 190, 38);
  doc.setLineWidth(0.2);
  doc.setDrawColor(0, 0, 0);
}

/** One payment's receipt as a PDF download. */
export function downloadPaymentReceipt(p: any) {
  const doc = new jsPDF();
  drawReceiptHeader(doc, p.schoolName, p.schoolLogoUrl);
  doc.setFontSize(10);
  doc.text(`Receipt No: ${p.receiptNumber}`, 20, 48);
  doc.text(`Date: ${new Date(p.paymentDate).toLocaleDateString('en-IN')}`, 150, 48);
  doc.text(`Student: ${p.studentName || '-'}`, 20, 58);
  doc.text(`Admission No: ${p.admissionNumber || '-'}`, 20, 63);
  doc.text(`Fee Head: ${p.feeCategoryName || 'Fee'}`, 20, 68);
  doc.text(`Amount: INR ${Number(p.amountPaid).toLocaleString('en-IN')}`, 20, 78);
  doc.text(`Mode: ${modeLabel(p.paymentMode)}`, 20, 83);
  if (p.transactionId) doc.text(`Transaction ID: ${p.transactionId}`, 20, 90);
  const period = periodLabel(p.monthFrom, p.monthTo);
  if (period) doc.text(`Period: ${period}`, 20, 97);
  doc.text(`Remarks: ${p.remarks || 'N/A'}`, 20, 107);
  doc.setFont('helvetica', 'italic');
  doc.text('Thank you for your payment.', 105, 128, { align: 'center' });
  save(doc, p.receiptNumber);
}

export { save as saveReceiptPdf };

// ---------------------------------------------------------------- numbered receipts (#25)

const inrText = (n: number) => `INR ${Number(n).toLocaleString('en-IN', { minimumFractionDigits: 0, maximumFractionDigits: 2 })}`;

/** One receipt as a PDF: fee lines with the months they cover, mode and reference, and CANCELLED / REFUNDED when reversed. */
export function receiptDoc(r: ReceiptView, school: { name?: string | null; logo?: string | null }): jsPDF {
  const doc = new jsPDF();
  drawReceiptHeader(doc, school.name ?? undefined, school.logo ?? undefined);
  doc.setFontSize(10);
  doc.text(`Receipt No: ${r.receiptNumber}`, 20, 48);
  doc.text(`Date: ${new Date(r.date).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })}`, 190, 48, { align: 'right' });
  doc.text(`Student: ${r.studentName}`, 20, 56);
  doc.text(`Admission No: ${r.admissionNumber || '-'}`, 20, 61);
  if (r.className) doc.text(`Class: ${r.className}`, 190, 56, { align: 'right' });
  autoTable(doc, {
    startY: 68,
    head: [['Fee', 'Period', 'Amount']],
    body: r.lines.map((l) => [l.category + (l.discount > 0 ? ` (discount ${inrText(l.discount)})` : ''), l.period || '-', inrText(l.amount)]),
    foot: [['Total received', '', inrText(r.total)]],
    theme: 'grid',
    headStyles: { fillColor: printAccentRgb() as [number, number, number] },
    footStyles: { fillColor: [245, 245, 245], textColor: [0, 0, 0], fontStyle: 'bold' },
    columnStyles: { 2: { halign: 'right' } },
    styles: { fontSize: 9 }
  });
  let y = ((doc as any).lastAutoTable?.finalY ?? 100) + 10;
  doc.text(`Paid by: ${modeLabel(r.paymentMode)}${r.source === 'PARENT_UPI' ? ' (reported by parent, checked by the school)' : ''}`, 20, y);
  if (r.transactionId) { y += 6; doc.text(`Transaction reference: ${r.transactionId}`, 20, y); }
  if (r.remarks) { y += 6; doc.text(`Note: ${r.remarks}`.slice(0, 110), 20, y); }
  if (r.collectedBy) { y += 6; doc.text(`Received by: ${r.collectedBy}`, 20, y); }
  if (r.status === 'REVERSED') {
    doc.setTextColor(200, 30, 30);
    doc.setFontSize(40);
    doc.text(r.refundMode ? 'REFUNDED' : 'CANCELLED', 105, 150, { align: 'center', angle: 20 });
    doc.setFontSize(10);
    y += 10;
    doc.text(`${r.refundMode ? `Refunded by ${modeLabel(r.refundMode)}` : 'Cancelled'} on ${new Date(r.reversedAt!).toLocaleDateString('en-IN')}: ${r.reversalReason ?? ''}`.slice(0, 110), 20, y);
    doc.setTextColor(0, 0, 0);
  }
  doc.setFont('helvetica', 'italic');
  doc.text('This is a computer-generated receipt.', 105, 285, { align: 'center' });
  return doc;
}

const fileNameOf = (r: ReceiptView) => `Receipt_${r.receiptNumber.replace(/[^A-Za-z0-9-]+/g, '_')}.pdf`;

export function downloadReceipt(r: ReceiptView, school: { name?: string | null; logo?: string | null }) {
  save(receiptDoc(r, school), r.receiptNumber.replace(/[^A-Za-z0-9-]+/g, '_'));
}

/** Opens the PDF in a new tab to look at before sharing or printing. */
export function previewReceipt(r: ReceiptView, school: { name?: string | null; logo?: string | null }) {
  const url = URL.createObjectURL(receiptDoc(r, school).output('blob'));
  const w = window.open(url, '_blank');
  if (!w) window.location.href = url;
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

/** Shares the PDF through the phone's share sheet (WhatsApp, email…); falls back to download. */
export async function shareReceipt(r: ReceiptView, school: { name?: string | null; logo?: string | null }): Promise<'shared' | 'downloaded'> {
  const file = new File([receiptDoc(r, school).output('blob')], fileNameOf(r), { type: 'application/pdf' });
  const nav = navigator as Navigator & { canShare?: (d: unknown) => boolean };
  if (nav.share && nav.canShare?.({ files: [file] })) {
    try {
      await nav.share({ files: [file], title: `Fee receipt ${r.receiptNumber}`, text: `Fee receipt ${r.receiptNumber} for ${r.studentName}` });
      return 'shared';
    } catch { /* cancelled: fall through to download */ }
  }
  downloadReceipt(r, school);
  return 'downloaded';
}
