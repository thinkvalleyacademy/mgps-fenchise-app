import React, { useEffect, useMemo, useState } from 'react';
import { jsPDF } from 'jspdf';
import { printAccentRgb } from '../theme';
import { bulkCollectFees, fetchFeeSettings } from '../api';
import { CheckCircle2, Download } from 'lucide-react';
import Dialog from './ui/Dialog';

interface BulkFeeCollectionModalProps {
    student: any;
    studentFees: any[];
    schoolId: string;
    academicYearId?: string;
    onClose: () => void;
    onSuccess: () => void;
}

type CollectionType = 'MONTH' | 'QUARTER' | 'YEAR';

function saveReceiptPdf(doc: jsPDF, receiptNumber: string) {
    const fileName = `Receipt_${receiptNumber || Date.now()}.pdf`;
    try {
        doc.save(fileName);
    } catch (err) {
        const blobUrl = URL.createObjectURL(doc.output('blob'));
        const link = document.createElement('a');
        link.href = blobUrl;
        link.download = fileName;
        document.body.appendChild(link);
        link.click();
        link.remove();
        URL.revokeObjectURL(blobUrl);
    }
}

function drawReceiptHeader(doc: jsPDF, schoolName: string, logoUrl?: string) {
    if (logoUrl) {
        try {
            doc.addImage(logoUrl, 20, 12, 24, 24);
        } catch (err) {
            console.warn('Unable to draw school logo on receipt', err);
        }
    }
    const accent = printAccentRgb();
    doc.setFontSize(20);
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

function previewAmountForFee(fee: any, collectionType: CollectionType) {
    const balance = fee.outstandingBalance ?? Math.max(0, (fee.totalDueTillDate || fee.amountDue) - fee.amountPaid - (fee.discountAmount || 0));
    if (fee.recurrenceType !== 'MONTHLY') {
        return balance > 0 ? balance : 0;
    }

    const paidThroughMonth = fee.paidThroughMonth || 0;
    const totalMonths = fee.totalMonthsInSession || 12;
    const remaining = Math.max(0, totalMonths - paidThroughMonth);
    if (remaining === 0) return 0;

    const monthsToCover = collectionType === 'MONTH' ? Math.min(1, remaining)
        : collectionType === 'QUARTER' ? Math.min(3, remaining)
            : remaining;
    return fee.amountDue * monthsToCover;
}

export default function BulkFeeCollectionModal({ student, studentFees, schoolId, academicYearId, onClose, onSuccess }: BulkFeeCollectionModalProps) {
    const [collectionType, setCollectionType] = useState<CollectionType>('MONTH');
    const [paymentMode, setPaymentMode] = useState<'CASH' | 'UPI' | 'ONLINE'>('CASH');
    const [transactionId, setTransactionId] = useState('');
    const [remarks, setRemarks] = useState('');
    const [yearlyDiscountPercent, setYearlyDiscountPercent] = useState<number>(0);
    const [isSubmitting, setIsSubmitting] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [result, setResult] = useState<any>(null);

    useEffect(() => {
        if (collectionType === 'YEAR') {
            fetchFeeSettings(schoolId)
                .then(settings => setYearlyDiscountPercent(settings.yearlyDiscountPercent || 0))
                .catch(() => setYearlyDiscountPercent(0));
        }
    }, [collectionType, schoolId]);

    const pendingFees = useMemo(() => studentFees.filter(sf => {
        const balance = sf.outstandingBalance ?? Math.max(0, (sf.totalDueTillDate || sf.amountDue) - sf.amountPaid - (sf.discountAmount || 0));
        return balance > 0;
    }), [studentFees]);

    const previewRows = useMemo(() => pendingFees.map(fee => {
        const beforeDiscount = previewAmountForFee(fee, collectionType);
        const discount = collectionType === 'YEAR' ? beforeDiscount * (yearlyDiscountPercent / 100) : 0;
        return {
            fee,
            beforeDiscount,
            discount,
            amountToCollect: Math.max(0, beforeDiscount - discount)
        };
    }).filter(row => row.beforeDiscount > 0), [pendingFees, collectionType, yearlyDiscountPercent]);

    const totalPending = pendingFees.reduce((sum, fee) => sum + (fee.outstandingBalance ?? 0), 0);
    const totalCollected = pendingFees.reduce((sum, fee) => sum + (fee.amountPaid ?? 0), 0);
    const totalToCollectNow = previewRows.reduce((sum, row) => sum + row.amountToCollect, 0);
    const totalDiscountNow = previewRows.reduce((sum, row) => sum + row.discount, 0);

    async function handleSubmit(e: React.FormEvent) {
        e.preventDefault();
        if (previewRows.length === 0) {
            setError('No pending fees to collect for the selected period.');
            return;
        }
        setIsSubmitting(true);
        setError(null);
        try {
            const payload = await bulkCollectFees({
                schoolId,
                studentId: student.studentId || student.id,
                academicYearId,
                collectionType,
                paymentMode,
                transactionId: paymentMode !== 'CASH' ? transactionId : undefined,
                remarks: remarks || undefined
            });
            setResult(payload);
            onSuccess();
        } catch (err) {
            setError(err instanceof Error ? err.message : 'Failed to collect fees');
        } finally {
            setIsSubmitting(false);
        }
    }

    function downloadConsolidatedReceipt() {
        if (!result) return;
        const payments: any[] = result.payments || [];
        const first = payments[0] || {};
        const doc = new jsPDF();
        drawReceiptHeader(doc, first.schoolName, first.schoolLogoUrl);

        doc.setFontSize(10);
        doc.text(`Receipt No: ${first.receiptNumber || '-'}`, 20, 48);
        doc.text(`Date: ${new Date().toLocaleDateString()}`, 150, 48);
        doc.text(`Student: ${student.firstName} ${student.lastName}`, 20, 58);
        doc.text(`Admission No: ${student.admissionNumber || '-'}`, 20, 63);
        doc.text(`Collection Type: ${result.collectionType}`, 20, 68);

        doc.setFillColor(245, 245, 245);
        doc.rect(20, 76, 170, 10, 'F');
        doc.setFont('helvetica', 'bold');
        doc.text('Fee Head', 24, 83);
        doc.text('Period', 100, 83);
        doc.text('Amount', 160, 83);
        doc.setFont('helvetica', 'normal');

        let y = 96;
        payments.forEach(p => {
            const period = p.monthFrom && p.monthTo ? `Month ${p.monthFrom}-${p.monthTo}` : '-';
            doc.text(p.feeCategoryName || 'Fee', 24, y);
            doc.text(period, 100, y);
            doc.text(`INR ${p.amountPaid.toLocaleString()}`, 160, y);
            y += 8;
        });

        doc.line(20, y, 190, y);
        y += 10;
        if (result.totalDiscountApplied > 0) {
            doc.text(`Discount Applied (${result.discountPercentApplied}%):`, 24, y);
            doc.text(`INR ${result.totalDiscountApplied.toLocaleString()}`, 160, y);
            y += 8;
        }
        doc.setFont('helvetica', 'bold');
        doc.text('Total Collected', 24, y);
        doc.text(`INR ${result.totalCollected.toLocaleString()}`, 160, y);
        doc.setFont('helvetica', 'normal');

        doc.text(`Payment Mode: ${paymentMode === 'ONLINE' ? 'Bank transfer / card' : paymentMode === 'UPI' ? 'UPI' : 'Cash'}`, 20, y + 16);
        doc.setFont('helvetica', 'italic');
        doc.text('Thank you for your payment.', 105, y + 36, { align: 'center' });

        saveReceiptPdf(doc, first.receiptNumber);
    }

    const studentName = `${student.firstName} ${student.lastName}`;
    const monthlyLeft = pendingFees.some(f => f.recurrenceType === 'MONTHLY');

    if (result) {
        return (
            <Dialog size="sm" title="Payment recorded" subtitle={studentName} onClose={onClose}
                footer={<>
                    <button type="button" className="secondary" onClick={onClose}>Done</button>
                    <button type="button" className="primary" onClick={downloadConsolidatedReceipt}><Download size={16} aria-hidden />Download receipt</button>
                </>}>
                <div style={{ textAlign: 'center', display: 'grid', gap: 6, justifyItems: 'center' }}>
                    <CheckCircle2 size={44} style={{ color: 'var(--good)' }} aria-hidden />
                    <strong style={{ fontSize: '1.6rem' }}>₹{Number(result.totalCollected).toLocaleString('en-IN')}</strong>
                    <span className="muted">
                        collected for {result.payments.length} fee{result.payments.length === 1 ? '' : 's'}
                        {result.totalDiscountApplied > 0 && ` · ₹${Number(result.totalDiscountApplied).toLocaleString('en-IN')} yearly discount`}
                    </span>
                </div>
            </Dialog>
        );
    }

    const periods: [CollectionType, string, string][] = [
        ['MONTH', 'This month', 'Next unpaid month'],
        ['QUARTER', '3 months', 'Next three months'],
        ['YEAR', 'Full year', yearlyDiscountPercent > 0 ? `${yearlyDiscountPercent}% discount` : 'Rest of the session']
    ];
    const modes: [typeof paymentMode, string][] = [['CASH', 'Cash'], ['UPI', 'UPI'], ['ONLINE', 'Bank / card']];

    return (
        <Dialog size="md" title="Collect payment" subtitle={`${studentName} · ₹${totalPending.toLocaleString('en-IN')} due so far`} onClose={onClose}
            footer={<>
                <button type="button" className="secondary" onClick={onClose}>Cancel</button>
                <button type="submit" form="collect-form" className="primary" disabled={isSubmitting || previewRows.length === 0}>
                    {isSubmitting ? 'Saving…' : `Receive ₹${totalToCollectNow.toLocaleString('en-IN')}`}
                </button>
            </>}>
            <form id="collect-form" onSubmit={handleSubmit} style={{ display: 'grid', gap: 16 }}>
                {monthlyLeft && (
                    <div className="field">
                        <span>Monthly fees: collect for</span>
                        <div className="segmented">
                            {periods.map(([k, label, sub]) => (
                                <button key={k} type="button" className={collectionType === k ? 'on' : ''} onClick={() => setCollectionType(k)}>
                                    <strong>{label}</strong><small>{sub}</small>
                                </button>
                            ))}
                        </div>
                    </div>
                )}

                <div className="table-wrap">
                    <table className="module-table">
                        <thead><tr><th>Fee</th><th className="num">Due so far</th><th className="num">Collect now</th></tr></thead>
                        <tbody>
                            {previewRows.map(row => (
                                <tr key={row.fee.id}>
                                    <td>{row.fee.feeCategoryName}</td>
                                    <td className="num">₹{Number(row.fee.outstandingBalance ?? 0).toLocaleString('en-IN')}</td>
                                    <td className="num">
                                        <strong>₹{row.amountToCollect.toLocaleString('en-IN')}</strong>
                                        {row.discount > 0 && <div className="fee-line-sub">−₹{row.discount.toLocaleString('en-IN')} discount</div>}
                                    </td>
                                </tr>
                            ))}
                            {previewRows.length === 0 && <tr><td colSpan={3} style={{ textAlign: 'center' }} className="muted">Nothing due for this period.</td></tr>}
                        </tbody>
                        {previewRows.length > 0 && (
                            <tfoot><tr><td><strong>Total</strong></td><td></td><td className="num"><strong>₹{totalToCollectNow.toLocaleString('en-IN')}</strong>{totalDiscountNow > 0 && <div className="fee-line-sub">saves ₹{totalDiscountNow.toLocaleString('en-IN')}</div>}</td></tr></tfoot>
                        )}
                    </table>
                </div>

                <div className="field">
                    <span>Paid by</span>
                    <div className="segmented">
                        {modes.map(([k, label]) => (
                            <button key={k} type="button" className={paymentMode === k ? 'on' : ''} onClick={() => setPaymentMode(k)}><strong>{label}</strong></button>
                        ))}
                    </div>
                </div>
                {paymentMode !== 'CASH' && (
                    <label className="field">
                        Transaction reference
                        <input value={transactionId} onChange={e => setTransactionId(e.target.value)} placeholder="UPI / bank reference number" required />
                    </label>
                )}
                <label className="field">
                    <span>Note <span className="help">optional</span></span>
                    <input value={remarks} onChange={e => setRemarks(e.target.value)} placeholder="e.g. Paid by father at the counter" />
                </label>
                {totalCollected > 0 && <p className="muted" style={{ margin: 0, fontSize: '0.82rem' }}>Already received this session for these fees: ₹{totalCollected.toLocaleString('en-IN')}.</p>}
                {error && <p className="error" style={{ margin: 0 }}>{error}</p>}
            </form>
        </Dialog>
    );
}
