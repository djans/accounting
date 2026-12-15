(function(){
    const btn = document.getElementById('billing-refresh');
    const spinner = document.getElementById('billing-spinner');
    const errorElement = document.getElementById('billing-error');
    const startInput = document.querySelector('input[name="startDate"]');
    const endInput = document.querySelector('input[name="endDate"]');
    function setLoading(on){ if(spinner) spinner.style.display = on ? '' : 'none'; if(btn) btn.disabled = on; }
    function formatCurrency(v){
        return new Intl.NumberFormat(undefined, {
            style:'currency', currency:'CAD', minimumFractionDigits:2, maximumFractionDigits:2
        }).format(Number(v) || 0);
    }
    async function readJson(response){
        if(!response.ok) throw new Error(`Billing report request failed with status ${response.status}`);
        return response.json();
    }
    async function refresh(){
        setLoading(true);
        if(errorElement) errorElement.hidden = true;
        try {
            const startDate = startInput?.value;
            const endDate = endInput?.value;
            if(!startDate || !endDate || startDate > endDate) {
                throw new Error('A valid report date range is required');
            }
            const query = new URLSearchParams({startDate, endDate});
            const [revenue, tax, statuses] = await Promise.all([
                fetch(`/api/reports/revenue?${query}`, {cache:'no-store'}).then(readJson),
                fetch(`/api/reports/tax-summary?${query}`, {cache:'no-store'}).then(readJson),
                fetch('/api/reports/invoice-status-summary', {cache:'no-store'}).then(readJson)
            ]);
            document.getElementById('totalRevenue').textContent = formatCurrency(revenue.totalRevenue);
            document.getElementById('totalPaid').textContent = formatCurrency(revenue.totalPaid);
            document.getElementById('outstanding').textContent = formatCurrency(revenue.totalOutstanding);
            document.getElementById('invoiceCount').textContent = revenue.invoiceCount;
            document.getElementById('totalGst').textContent = formatCurrency(tax.totalGst);
            document.getElementById('totalQst').textContent = formatCurrency(tax.totalQst);
            document.getElementById('totalHst').textContent = formatCurrency(tax.totalHst);
            document.getElementById('totalOtherTax').textContent = formatCurrency(tax.totalOther);
            document.getElementById('totalTax').textContent = formatCurrency(tax.totalTax);
            ['draft','sent','viewed','partiallyPaid','paid','credited','overdue','cancelled','refunded']
                .forEach(key => {
                    const element = document.getElementById(`status-${key}`);
                    if(element) element.textContent = statuses[key] ?? 0;
                });
        } catch (e) {
            console.error('Billing refresh failed', e);
            if(errorElement) {
                errorElement.textContent = errorElement.dataset.errorMessage;
                errorElement.hidden = false;
            }
        } finally {
            setLoading(false);
        }
    }
    if (btn) btn.addEventListener('click', refresh);
})();
