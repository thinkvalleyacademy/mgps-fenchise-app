/**
 * On phones, tables are shown as one card per row (see styles.css, "Tables as cards").
 * Each cell needs its column name for that, so copy the header text onto every body
 * cell as data-label. Runs whenever the page changes, so no screen has to do it itself.
 */
function labelTables(root: ParentNode) {
  root.querySelectorAll<HTMLTableElement>('table.module-table').forEach((table) => {
    const heads = [...table.querySelectorAll<HTMLTableCellElement>('thead th')].map((th) => th.textContent?.trim() ?? '');
    if (heads.length === 0 || table.classList.contains('keep-table')) return;
    // Marked with data attributes (not classes) so React re-renders never strip them.
    if (table.dataset.stack !== '1') table.dataset.stack = '1';
    const wrap = table.parentElement;
    if (wrap?.classList.contains('table-wrap') && wrap.dataset.stack !== '1') wrap.dataset.stack = '1';
    table.querySelectorAll<HTMLTableRowElement>('tbody tr, tfoot tr').forEach((tr) => {
      let col = 0;
      [...tr.cells].forEach((cell) => {
        const label = heads[col] ?? '';
        if (cell.dataset.label !== label) cell.dataset.label = label;
        col += cell.colSpan || 1;
      });
    });
  });
}

export function startTableLabels() {
  let queued = false;
  const run = () => { queued = false; labelTables(document); };
  new MutationObserver(() => {
    if (!queued) { queued = true; requestAnimationFrame(run); }
  }).observe(document.body, { childList: true, subtree: true, characterData: true });
  run();
}
