import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { ChevronDown, ChevronUp, ChevronLeft, ChevronRight, Search } from 'lucide-react';

/** Shared pieces for searchable, sortable, paged lists (students, staff, users). */

export type SortState<K extends string> = { key: K; dir: 'asc' | 'desc' };

export function useSorted<T, K extends string>(items: T[], sort: SortState<K>, valueOf: (item: T, key: K) => string | number | null | undefined): T[] {
  return useMemo(() => {
    const sign = sort.dir === 'asc' ? 1 : -1;
    return [...items].sort((a, b) => {
      const va = valueOf(a, sort.key);
      const vb = valueOf(b, sort.key);
      if (va == null || va === '') return 1;
      if (vb == null || vb === '') return -1;
      if (typeof va === 'number' && typeof vb === 'number') return (va - vb) * sign;
      return String(va).localeCompare(String(vb), 'en', { numeric: true, sensitivity: 'base' }) * sign;
    });
  }, [items, sort, valueOf]);
}

/** Page through a list; jumps back to page 1 whenever `resetKey` changes (new search or filter). */
export function usePaged<T>(items: T[], pageSize: number, resetKey: string) {
  const [page, setPage] = useState(1);
  useEffect(() => { setPage(1); }, [resetKey, pageSize]);
  const pages = Math.max(1, Math.ceil(items.length / pageSize));
  const current = Math.min(page, pages);
  const slice = items.slice((current - 1) * pageSize, current * pageSize);
  return { page: current, pages, setPage, slice, from: items.length ? (current - 1) * pageSize + 1 : 0, to: Math.min(current * pageSize, items.length) };
}

/** A clickable column heading that shows and toggles the sort order. */
export function SortHeader<K extends string>({ label, sortKey, sort, onSort, className }: {
  label: string; sortKey: K; sort: SortState<K>; onSort: (s: SortState<K>) => void; className?: string;
}) {
  const active = sort.key === sortKey;
  return (
    <th className={className} aria-sort={active ? (sort.dir === 'asc' ? 'ascending' : 'descending') : 'none'}>
      <button type="button" className="sort-button" onClick={() => onSort({ key: sortKey, dir: active && sort.dir === 'asc' ? 'desc' : 'asc' })}>
        {label}
        {active ? (sort.dir === 'asc' ? <ChevronUp size={14} aria-hidden /> : <ChevronDown size={14} aria-hidden />) : <span className="sort-spacer" aria-hidden />}
      </button>
    </th>
  );
}

export function Pager({ page, pages, from, to, total, onPage, noun = 'results' }: {
  page: number; pages: number; from: number; to: number; total: number; onPage: (p: number) => void; noun?: string;
}) {
  return (
    <div className="pager">
      <span className="muted">{total === 0 ? `No ${noun}` : `${from}–${to} of ${total} ${noun}`}</span>
      {pages > 1 && (
        <div className="pager-buttons">
          <button type="button" className="secondary small" disabled={page <= 1} onClick={() => onPage(page - 1)} aria-label="Previous page"><ChevronLeft size={16} /></button>
          <span className="muted">Page {page} of {pages}</span>
          <button type="button" className="secondary small" disabled={page >= pages} onClick={() => onPage(page + 1)} aria-label="Next page"><ChevronRight size={16} /></button>
        </div>
      )}
    </div>
  );
}

export function SearchBox({ value, onChange, placeholder, label }: { value: string; onChange: (v: string) => void; placeholder: string; label: string }) {
  return (
    <div className="search-input">
      <Search size={16} aria-hidden />
      <input type="search" value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} aria-label={label} />
    </div>
  );
}

/** Toolbar row above a directory table: search, filters and the result count. */
export function DirectoryToolbar({ children }: { children: ReactNode }) {
  return <div className="directory-toolbar">{children}</div>;
}

/** Digits only, for matching phone numbers whatever their formatting (or masking). */
export const digits = (v?: string | null) => (v ?? '').replace(/\D/g, '');
