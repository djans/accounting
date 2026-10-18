(function () {
    const rowIds = new WeakMap();
    let nextRowId = 1;

    function parseValue(td, numeric) {
        const text = (td.textContent || '').trim();
        if (numeric) {
            let s = text.replace(/[\s,$€£¥]/g, '');
            const neg = /^\(.+\)$/.test(s);
            s = s.replace(/[()]/g, '');
            const n = parseFloat(s);
            if (!isNaN(n)) return neg ? -n : n;
        }
        return text.toLowerCase();
    }

    function parseDateValue(td) {
        const value = (td.dataset.sortValue || td.textContent || '').trim();
        if (!value || value === '—' || value === '-') return null;
        const isoValue = value.match(/^\d{4}-\d{2}-\d{2}(?:T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?)?/);
        const timestamp = Date.parse(isoValue ? isoValue[0] : value);
        return Number.isNaN(timestamp) ? null : timestamp;
    }

    function isDateColumn(th, rows, index) {
        if (th.dataset.sortType) return th.dataset.sortType === 'date';
        const label = (th.dataset.sortLabel || th.textContent || '').replace(/[▲▼]/g, '').trim();
        if (/date|updated|mise à jour|échéance|filed|completed|created|posted/i.test(label)
                || /^(start|end|début|fin|period)$/i.test(label)) {
            return true;
        }
        return rows.some(row => row.cells[index] && /^\d{4}-\d{2}-\d{2}/.test(row.cells[index].textContent.trim()));
    }

    function dateSortSignature(table) {
        const column = table._defaultDateSortColumn;
        return Array.from(table.tBodies[0].rows).map(row => {
            if (!rowIds.has(row)) rowIds.set(row, nextRowId++);
            const value = row.cells[column] ? parseDateValue(row.cells[column]) : null;
            return rowIds.get(row) + ':' + (value === null ? '' : value);
        }).join('|');
    }

    function cmp(a, b) {
        if (typeof a === 'number' && typeof b === 'number') return a - b;
        return String(a).localeCompare(String(b), undefined, { numeric: true });
    }

    function sortTable(table, idx, th, numeric, date, preferredDirection) {
        const tbody = table.tBodies[0];
        if (!tbody) return;
        const current = th.getAttribute('data-sort-dir');
        const dir = preferredDirection || (current === 'asc' ? 'desc' : 'asc');

        table.querySelectorAll('th').forEach(other => {
            other.removeAttribute('data-sort-dir');
            const arr = other.querySelector('.sort-arrow');
            if (arr) arr.textContent = '';
        });
        th.setAttribute('data-sort-dir', dir);
        const arrow = th.querySelector('.sort-arrow');
        if (arrow) arrow.textContent = dir === 'asc' ? ' ▲' : ' ▼';

        const rows = Array.from(tbody.rows);
        rows.sort((r1, r2) => {
            const c1 = r1.cells[idx];
            const c2 = r2.cells[idx];
            if (!c1 || !c2) return 0;
            if (date) {
                const d1 = parseDateValue(c1);
                const d2 = parseDateValue(c2);
                if (d1 === null || d2 === null) {
                    if (d1 === null && d2 === null) return 0;
                    return d1 === null ? 1 : -1;
                }
                const result = d1 - d2;
                return dir === 'asc' ? result : -result;
            }
            const result = cmp(parseValue(c1, numeric), parseValue(c2, numeric));
            return dir === 'asc' ? result : -result;
        });
        rows.forEach(r => tbody.appendChild(r));
        if (Number.isInteger(table._defaultDateSortColumn)) {
            table._lastDateSortSignature = dateSortSignature(table);
        }
    }

    function sortTableByDate(table) {
        const head = table && table.tHead;
        const tbody = table && table.tBodies[0];
        if (!head || !head.rows.length || !tbody) return;
        const rows = Array.from(tbody.rows);
        const ths = head.rows[0].cells;
        const dateColumn = Array.from(ths).findIndex((th, index) => isDateColumn(th, rows, index));
        if (dateColumn >= 0) {
            const previousDateColumn = table._defaultDateSortColumn;
            table._defaultDateSortColumn = dateColumn;
            const signature = dateSortSignature(table);
            if (previousDateColumn === dateColumn && table._lastDateSortSignature === signature) return;
            sortTable(table, dateColumn, ths[dateColumn], false, true, 'desc');
        }
    }

    function wireTable(table) {
        const head = table.tHead;
        if (!head || !head.rows.length) return;
        const ths = head.rows[0].cells;
        const rows = table.tBodies[0] ? Array.from(table.tBodies[0].rows) : [];
        const firstRow = rows[0];
        const hasDateColumn = Array.from(ths).some((th, index) => isDateColumn(th, rows, index));
        if (!table.matches('table.table-portal, table.portal-table') && !hasDateColumn) return;

        Array.from(ths).forEach((th, i) => {
            const label = (th.textContent || '').trim();
            if (!label) return; // skip action / blank columns
            th.dataset.sortLabel = label;

            const numeric = th.classList.contains('num') ||
                (firstRow && firstRow.cells[i] && firstRow.cells[i].classList.contains('num'));
            const date = isDateColumn(th, rows, i);

            th.style.cursor = 'pointer';
            th.style.userSelect = 'none';
            th.classList.add('sortable-header');

            const arrow = document.createElement('span');
            arrow.className = 'sort-arrow';
            arrow.style.opacity = '0.55';
            arrow.style.fontSize = '0.75em';
            arrow.style.marginLeft = '0.25rem';
            th.appendChild(arrow);

            th.addEventListener('click', () => sortTable(table, i, th, numeric, date));
        });

        sortTableByDate(table);
        if (Number.isInteger(table._defaultDateSortColumn) && !table._dateSortObserver) {
            // Track asynchronous row replacements without reacting to the moves made by sorting.
            table._dateSortObserver = new MutationObserver(() => sortTableByDate(table));
            table._dateSortObserver.observe(table.tBodies[0], { childList: true });
        }
    }

    document.addEventListener('DOMContentLoaded', () => {
        document.querySelectorAll('table').forEach(wireTable);
    });
})();
