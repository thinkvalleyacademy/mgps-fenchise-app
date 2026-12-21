import { useCallback, useMemo, useState, type ReactNode } from 'react';
import { ErrorState, SkeletonRows } from './States';
import { DirectoryToolbar, Pager, SearchBox, SortHeader, usePaged, useSorted, type SortState } from './Directory';

export type Column<T> = {
  key: string;
  label: string;
  render: (row: T) => ReactNode;
  /** Present when the column can be sorted. */
  sortValue?: (row: T) => string | number | null | undefined;
};

export type Filter<T> = {
  label: string;
  /** First option is the "everything" choice. */
  options: { value: string; label: string }[];
  test: (row: T, value: string) => boolean;
};

/**
 * A searchable, filterable, sortable and paged table. Shows skeletons while loading,
 * an error with Retry when loading failed, and different messages for "nothing yet"
 * and "nothing matches".
 */
export default function DataDirectory<T>({ rows, rowKey, columns, matches, searchPlaceholder, filters = [], loading, error, onRetry, emptyText, noun, defaultSort, actions }: {
  rows: T[];
  rowKey: (row: T) => string;
  columns: Column<T>[];
  matches: (row: T, query: string) => boolean;
  searchPlaceholder: string;
  filters?: Filter<T>[];
  loading: boolean;
  error?: string | null;
  onRetry: () => void;
  emptyText: string;
  noun: [string, string];
  defaultSort: SortState<string>;
  actions?: (row: T) => ReactNode;
}) {
  const [search, setSearch] = useState('');
  const [values, setValues] = useState<string[]>(() => filters.map((f) => f.options[0]?.value ?? ''));
  const [sort, setSort] = useState<SortState<string>>(defaultSort);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return rows.filter((r) => (!q || matches(r, q)) && filters.every((f, i) => !values[i] || f.test(r, values[i])));
  }, [rows, search, values, filters, matches]);

  const valueOf = useCallback((r: T, key: string) => columns.find((c) => c.key === key)?.sortValue?.(r), [columns]);
  const sorted = useSorted(filtered, sort, valueOf);
  const { page, pages, setPage, slice, from, to } = usePaged(sorted, 25, `${search}|${values.join('|')}|${sort.key}${sort.dir}`);
  const filtersOn = Boolean(search) || values.some((v, i) => v !== (filters[i]?.options[0]?.value ?? ''));
  const colCount = columns.length + (actions ? 1 : 0);

  return (
    <div className="layout" style={{ gap: 12 }}>
      <DirectoryToolbar>
        <SearchBox value={search} onChange={setSearch} placeholder={searchPlaceholder} label={`Search ${noun[1]}`} />
        {filters.map((f, i) => (
          <select key={f.label} value={values[i]} aria-label={f.label}
            onChange={(e) => setValues((cur) => cur.map((v, j) => (j === i ? e.target.value : v)))}>
            {f.options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
          </select>
        ))}
        {filtersOn && <button type="button" className="link-button" onClick={() => { setSearch(''); setValues(filters.map((f) => f.options[0]?.value ?? '')); }}>Clear</button>}
      </DirectoryToolbar>

      {error ? <ErrorState message={error} onRetry={onRetry} /> : loading ? <div className="card"><SkeletonRows rows={6} height={22} label={`Loading ${noun[1]}`} /></div> : (
        <>
          <div className="table-wrap">
            <table className="module-table">
              <thead>
                <tr>
                  {columns.map((c) => c.sortValue
                    ? <SortHeader key={c.key} label={c.label} sortKey={c.key} sort={sort} onSort={setSort} />
                    : <th key={c.key}>{c.label}</th>)}
                  {actions && <th>Actions</th>}
                </tr>
              </thead>
              <tbody>
                {slice.length === 0 ? (
                  <tr><td colSpan={colCount} className="muted">{rows.length === 0 ? emptyText : `No ${noun[1]} match. Try a different search or clear the filters.`}</td></tr>
                ) : slice.map((r) => (
                  <tr key={rowKey(r)}>
                    {columns.map((c) => <td key={c.key}>{c.render(r)}</td>)}
                    {actions && <td>{actions(r)}</td>}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={page} pages={pages} from={from} to={to} total={sorted.length} onPage={setPage} noun={sorted.length === 1 ? noun[0] : noun[1]} />
        </>
      )}
    </div>
  );
}
