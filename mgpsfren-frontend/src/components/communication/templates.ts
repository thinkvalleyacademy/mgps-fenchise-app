import type { FileUpload } from '../../api';

/** Starter notices every school gets, in English and Hindi. Words in {braces} are filled in before sending. */
export type StarterTemplate = { id: string; name: string; title: string; body: string; titleHi: string; bodyHi: string };

export const STARTER_TEMPLATES: StarterTemplate[] = [
  {
    id: 'holiday', name: 'Holiday',
    title: 'School closed on {date}',
    body: 'Dear parents,\nThe school will remain closed on {date} for {occasion}. Classes resume on {reopen date}.\nThank you.',
    titleHi: '{date} को विद्यालय बंद रहेगा',
    bodyHi: 'प्रिय अभिभावक,\n{occasion} के अवसर पर {date} को विद्यालय बंद रहेगा। कक्षाएँ {reopen date} से फिर शुरू होंगी।\nधन्यवाद।'
  },
  {
    id: 'ptm', name: 'Parent–teacher meeting',
    title: 'Parent–teacher meeting on {date}',
    body: 'Dear parents,\nA parent–teacher meeting will be held on {date} from {time}. Please come to your child’s classroom to talk about their progress.\nThank you.',
    titleHi: '{date} को अभिभावक-शिक्षक बैठक',
    bodyHi: 'प्रिय अभिभावक,\n{date} को {time} बजे से अभिभावक-शिक्षक बैठक होगी। बच्चे की प्रगति पर बात करने के लिए कृपया उसकी कक्षा में आएँ।\nधन्यवाद।'
  },
  {
    id: 'fees', name: 'Fee reminder',
    title: 'Fee reminder: please pay by {date}',
    body: 'Dear parents,\nThis is a reminder that the {term} fee is due by {date}. You can see your child’s amount under Fees in the app. Please ignore this if you have already paid.\nThank you.',
    titleHi: 'शुल्क अनुस्मारक: कृपया {date} तक जमा करें',
    bodyHi: 'प्रिय अभिभावक,\nयाद दिला दें कि {term} का शुल्क {date} तक जमा करना है। बच्चे की राशि ऐप में शुल्क (Fees) में देखें। यदि आप भुगतान कर चुके हैं तो कृपया इसे अनदेखा करें।\nधन्यवाद।'
  },
  {
    id: 'event', name: 'Event or celebration',
    title: '{event} on {date}',
    body: 'Dear parents,\nWe are celebrating {event} on {date}. Please send your child dressed in {dress}.\nThank you.',
    titleHi: '{date} को {event}',
    bodyHi: 'प्रिय अभिभावक,\n{date} को हम {event} मना रहे हैं। कृपया बच्चे को {dress} पहनाकर भेजें।\nधन्यवाद।'
  },
  {
    id: 'closure', name: 'Sudden closure',
    title: 'School closed on {date} due to {reason}',
    body: 'Dear parents,\nDue to {reason}, the school will remain closed on {date}. Please stay safe.\nThank you.',
    titleHi: '{reason} के कारण {date} को विद्यालय बंद',
    bodyHi: 'प्रिय अभिभावक,\n{reason} के कारण {date} को विद्यालय बंद रहेगा। कृपया सुरक्षित रहें।\nधन्यवाद।'
  },
  {
    id: 'timing', name: 'Change of timings',
    title: 'New school timings from {date}',
    body: 'Dear parents,\nFrom {date}, school timings will be {time}. Please plan drop-off and pick-up to match.\nThank you.',
    titleHi: '{date} से विद्यालय का नया समय',
    bodyHi: 'प्रिय अभिभावक,\n{date} से विद्यालय का समय {time} रहेगा। कृपया बच्चे को छोड़ने और लेने का समय इसी के अनुसार रखें।\nधन्यवाद।'
  }
];

/** Words still in {braces}: a template not yet filled in. */
export function unfilled(...texts: (string | undefined | null)[]): string[] {
  const found = new Set<string>();
  texts.forEach((t) => (t ?? '').replace(/\{([^{}\n]{1,40})\}/g, (_, w: string) => { found.add(w); return ''; }));
  return [...found];
}

export const MAX_FILE_MB = 5;
const TYPES = ['image/png', 'image/jpeg', 'image/gif', 'image/webp', 'application/pdf'];

/** A photo or PDF picked by the user, as the server takes it. Rejects other types and big files. */
export function readAttachment(file: File): Promise<FileUpload> {
  if (!TYPES.includes(file.type)) return Promise.reject(new Error('Attach a photo (JPG, PNG) or a PDF.'));
  if (file.size > MAX_FILE_MB * 1024 * 1024) return Promise.reject(new Error(`That file is over ${MAX_FILE_MB} MB. Attach a smaller one.`));
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve({ name: file.name, dataUrl: String(reader.result) });
    reader.onerror = () => reject(new Error('Could not read the file'));
    reader.readAsDataURL(file);
  });
}

export function when(iso?: string | null): string {
  if (!iso) return '';
  const d = new Date(iso);
  const today = new Date();
  const sameDay = d.toDateString() === today.toDateString();
  return sameDay
    ? d.toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' })
    : d.toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
}
