(function () {
    const dateToIso = date => {
        const year = date.getFullYear();
        const month = String(date.getMonth() + 1).padStart(2, '0');
        const day = String(date.getDate()).padStart(2, '0');
        return `${year}-${month}-${day}`;
    };

    function rangeFor(filter) {
        const today = new Date();
        const year = today.getFullYear();
        const preset = filter.querySelector('[data-date-preset]').value;

        switch (preset) {
            case 'this-month':
                return {
                    start: dateToIso(new Date(year, today.getMonth(), 1)),
                    end: dateToIso(new Date(year, today.getMonth() + 1, 0))
                };
            case 'current-period':
                return {
                    start: filter.dataset.currentPeriodStart,
                    end: filter.dataset.currentPeriodEnd
                };
            case 'previous-period':
                return {
                    start: filter.dataset.previousPeriodStart,
                    end: filter.dataset.previousPeriodEnd
                };
            case 'this-year':
                return {start: `${year}-01-01`, end: `${year}-12-31`};
            case 'last-year':
                return {start: `${year - 1}-01-01`, end: `${year - 1}-12-31`};
            case 'custom':
                return {
                    start: filter.querySelector('[data-date-from]').value,
                    end: filter.querySelector('[data-date-to]').value
                };
            default:
                return {start: '', end: ''};
        }
    }

    document.querySelectorAll('[data-list-filter]').forEach(filter => {
        const preset = filter.querySelector('[data-date-preset]');
        const customRange = filter.querySelector('[data-custom-date-range]');
        const statusFilter = filter.querySelector('[data-status-filter]');
        const statusFilterOptions = statusFilter
            ? Array.from(statusFilter.querySelectorAll('[data-status-filter-option]'))
            : [];
        const selectAllStatuses = statusFilter
            ? statusFilter.querySelector('[data-status-select-all]')
            : null;
        const selectNoStatuses = statusFilter
            ? statusFilter.querySelector('[data-status-select-none]')
            : null;
        const customerFilterId = filter.dataset.customerFilterId;
        const customerFilter = customerFilterId
            ? document.getElementById(customerFilterId)
            : null;
        const vendorFilterId = filter.dataset.vendorFilterId;
        const vendorFilter = vendorFilterId
            ? document.getElementById(vendorFilterId)
            : null;
        const textFilterId = filter.dataset.textFilterId;
        const textFilter = textFilterId ? document.getElementById(textFilterId) : null;
        const rows = document.querySelectorAll(filter.dataset.rowsSelector);
        const noMatches = document.querySelector(filter.dataset.noMatchesSelector);
        const rangeError = filter.querySelector('[data-filter-range-error]');

        function applyFilters() {
            const range = rangeFor(filter);
            const invalidRange = Boolean(range.start && range.end && range.start > range.end);
            const selectedCustomer = customerFilter ? customerFilter.value : '';
            const selectedVendor = vendorFilter ? vendorFilter.value : '';
            const searchText = textFilter
                ? textFilter.value.trim().toLocaleLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '')
                : '';
            const selectedStatuses = statusFilterOptions
                .filter(option => option.checked)
                .map(option => option.value);
            let visibleRows = 0;

            if (rangeError) {
                rangeError.hidden = !invalidRange;
            }

            rows.forEach(row => {
                const rowDate = row.dataset.listDate || '';
                const matchesDate = !invalidRange
                    && (!range.start || (rowDate && rowDate >= range.start))
                    && (!range.end || (rowDate && rowDate <= range.end));
                const matchesCustomer = !selectedCustomer
                    || row.dataset.listCustomerId === selectedCustomer;
                const matchesVendor = !selectedVendor
                    || row.dataset.listVendorId === selectedVendor;
                const matchesText = !searchText || Array.from(row.cells)
                    .slice(0, -1)
                    .map(cell => cell.textContent)
                    .join(' ')
                    .toLocaleLowerCase()
                    .normalize('NFD')
                    .replace(/[\u0300-\u036f]/g, '')
                    .includes(searchText);
                const rowStatuses = [row.dataset.listStatus, row.dataset.listReconciliationStatus]
                    .filter(Boolean);
                const matchesStatus = !statusFilter
                    || selectedStatuses.some(status => rowStatuses.includes(status));
                const visible = matchesDate && matchesCustomer && matchesVendor && matchesText && matchesStatus;
                row.hidden = !visible;
                if (visible) {
                    visibleRows++;
                }
            });

            if (noMatches) {
                noMatches.hidden = rows.length === 0 || visibleRows > 0 || invalidRange;
            }
            if (typeof window.updateTableTotals === 'function') {
                window.updateTableTotals();
            }
        }

        function updateControls() {
            const showCustomRange = preset.value === 'custom';
            customRange.hidden = !showCustomRange;
            customRange.classList.toggle('d-flex', showCustomRange);
            syncStatusSelectionControls();
            applyFilters();
        }

        function syncStatusSelectionControls() {
            if (!statusFilter) {
                return;
            }
            const selectedCount = statusFilterOptions.filter(option => option.checked).length;
            if (selectAllStatuses) {
                selectAllStatuses.checked = statusFilterOptions.length > 0
                    && selectedCount === statusFilterOptions.length;
            }
            if (selectNoStatuses) {
                selectNoStatuses.checked = selectedCount === 0;
            }
        }

        preset.addEventListener('change', updateControls);
        filter.querySelectorAll('[data-date-from], [data-date-to]')
            .forEach(input => input.addEventListener('change', applyFilters));
        statusFilterOptions.forEach(option => option.addEventListener('change', () => {
            syncStatusSelectionControls();
            applyFilters();
        }));
        if (selectAllStatuses) {
            selectAllStatuses.addEventListener('change', () => {
                if (selectAllStatuses.checked) {
                    statusFilterOptions.forEach(option => { option.checked = true; });
                }
                syncStatusSelectionControls();
                applyFilters();
            });
        }
        if (selectNoStatuses) {
            selectNoStatuses.addEventListener('change', () => {
                if (selectNoStatuses.checked) {
                    statusFilterOptions.forEach(option => { option.checked = false; });
                }
                syncStatusSelectionControls();
                applyFilters();
            });
        }
        if (customerFilter) {
            customerFilter.addEventListener('change', applyFilters);
        }
        if (vendorFilter) {
            vendorFilter.addEventListener('change', applyFilters);
        }
        if (textFilter) {
            textFilter.addEventListener('input', applyFilters);
        }
        updateControls();
    });
})();
