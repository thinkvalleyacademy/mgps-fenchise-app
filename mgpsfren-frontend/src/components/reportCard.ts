import { jsPDF } from 'jspdf';
import autoTable from 'jspdf-autotable';
import { printAccentRgb, printTableHeadStyles } from '../theme';

/** One child's report card for one exam: what the teacher's results screen and the parent portal both print. */
export type ReportCard = {
  schoolName?: string | null;
  examName: string;
  examDate?: string | null;
  className?: string | null;
  studentName: string;
  admissionNumber?: string | null;
  marksObtained?: number | null;
  maxMarks?: number | null;
  percentage?: number | null;
  grade?: string | null;
  rank?: number | null;
  ratings?: { skillArea: string; rating: string }[];
  remarks?: string | null;
  /** Marks per subject, when the exam had papers. */
  subjects?: { subject: string; marks?: number | null; maxMarks?: number | null; absent?: boolean }[];
};

const slug = (s: string) => s.trim().replace(/\s+/g, '_').replace(/[^\w-]/g, '');

export function reportCardFileName(card: ReportCard): string {
  return `${slug(card.studentName)}_${slug(card.examName)}.pdf`;
}

const BOTTOM = 270; // lowest line of body text, leaving room for the page edge
const LINE = 5.5;

/** Builds the PDF; `save` downloads it (tests and callers that only need the document pass false). */
export function reportCardPdf(card: ReportCard, save = true): jsPDF {
  const doc = new jsPDF();
  drawCard(doc, card);
  if (save) doc.save(reportCardFileName(card));
  return doc;
}

/** Every card in one file, each child starting on a new page: for printing a whole class at once. */
export function reportCardsPdf(cards: ReportCard[], fileName: string, save = true): jsPDF {
  const doc = new jsPDF();
  cards.forEach((card, i) => {
    if (i > 0) doc.addPage();
    drawCard(doc, card);
  });
  if (save) doc.save(fileName);
  return doc;
}

function drawCard(doc: jsPDF, card: ReportCard) {
  const accent = printAccentRgb();
  let y = 20;
  doc.setFontSize(16);
  doc.setTextColor(...accent);
  doc.text(card.schoolName || 'Progress report', 105, y, { align: 'center' });
  doc.setTextColor(0, 0, 0);
  doc.setDrawColor(...accent);
  doc.setLineWidth(0.8);
  doc.line(20, y + 3, 190, y + 3);
  doc.setLineWidth(0.2);
  doc.setDrawColor(0, 0, 0);
  y += 10;
  doc.setFontSize(12);
  doc.text([card.examName, card.className].filter(Boolean).join(' · '), 105, y, { align: 'center' });
  if (card.examDate) {
    y += 6;
    doc.setFontSize(10);
    doc.text(new Date(`${card.examDate}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'long', year: 'numeric' }), 105, y, { align: 'center' });
  }
  y += 14;
  doc.setFontSize(11);
  doc.text(`Student: ${card.studentName}`, 20, y);
  if (card.admissionNumber) doc.text(`Admission no: ${card.admissionNumber}`, 120, y);
  y += 12;

  if (card.maxMarks) {
    const percentage = card.percentage ?? Math.round(((card.marksObtained ?? 0) / card.maxMarks) * 1000) / 10;
    doc.setFontSize(12);
    doc.text('Marks', 20, y); y += 7;
    doc.setFontSize(11);
    const parts = [`Total: ${card.marksObtained ?? 0} / ${card.maxMarks}`, `Percentage: ${percentage}%`, `Grade: ${card.grade ?? '-'}`];
    if (card.rank) parts.push(`Rank: ${card.rank}`);
    doc.text(parts.join('   '), 20, y);
    y += 12;
  } else if (card.grade) {
    doc.setFontSize(11);
    doc.text(`Grade: ${card.grade}`, 20, y);
    y += 12;
  }

  if (card.subjects && card.subjects.length > 0) {
    if (y > BOTTOM - 30) { doc.addPage(); y = 20; }
    doc.setFontSize(12);
    doc.text('Subjects', 20, y);
    autoTable(doc, {
      startY: y + 3, margin: { left: 20, right: 20 },
      head: [['Subject', 'Marks', 'Out of']],
      body: card.subjects.map((x) => [x.subject, x.absent ? 'Absent' : String(x.marks ?? '-'), x.maxMarks != null ? String(x.maxMarks) : '']),
      styles: { fontSize: 10 }, headStyles: printTableHeadStyles()
    });
    y = ((doc as any).lastAutoTable?.finalY ?? y) + 10;
  }

  if (card.ratings && card.ratings.length > 0) {
    if (y > BOTTOM - 30) { doc.addPage(); y = 20; }
    doc.setFontSize(12);
    doc.text('Skill areas', 20, y);
    autoTable(doc, {
      startY: y + 3, margin: { left: 20, right: 20 },
      head: [['Skill area', 'Rating']], body: card.ratings.map((r) => [r.skillArea, r.rating]),
      styles: { fontSize: 10 }, headStyles: printTableHeadStyles()
    });
    y = ((doc as any).lastAutoTable?.finalY ?? y) + 10;
  }

  if (card.remarks) {
    if (y > BOTTOM - 20) { doc.addPage(); y = 20; }
    doc.setFontSize(12);
    doc.text("Teacher's remarks", 20, y); y += 7;
    doc.setFontSize(11);
    // Long remarks carry on to the next page rather than running off this one.
    const lines: string[] = doc.splitTextToSize(card.remarks, 170);
    for (const line of lines) {
      if (y > BOTTOM) { doc.addPage(); y = 20; }
      doc.text(line, 20, y);
      y += LINE;
    }
    y += 6;
  }

  // Signatures sit at the foot of the last page, never on top of the report.
  if (y + 20 > 285) { doc.addPage(); y = 40; } else y = Math.max(y + 20, 250);
  doc.setFontSize(11);
  doc.text('Class teacher', 30, y);
  doc.text('Principal', 105, y, { align: 'center' });
  doc.text('Parent', 175, y, { align: 'right' });
}
