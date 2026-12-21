import { jsPDF } from 'jspdf';
import { printAccentRgb } from '../../theme';

export const PAYMENT_MODE_LABEL: Record<string, string> = {
  CASH: 'Cash', UPI: 'UPI', ONLINE: 'Bank transfer / card', BANK_TRANSFER: 'Bank transfer', CARD: 'Card', CHEQUE: 'Cheque'
};
export const modeLabel = (m?: string | null) => (m ? PAYMENT_MODE_LABEL[m] ?? m.replace(/_/g, ' ').toLowerCase() : '—');

const MONTHS = ['Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec', 'Jan', 'Feb', 'Mar'];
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
