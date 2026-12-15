# Provincial tax support

## Product scope

Tax configuration is maintained by each company. The company is responsible
for configuring its tax agencies, tax items and rates, sales and purchase
accounts, return-line mappings, tax groups, and tax codes.

For invoices, the customer's province takes precedence when selecting the
province-matching tax code; when it is absent, the company's default tax
province is used (Québec for new companies). An explicitly selected regime
takes precedence over both. When a matching company tax code has a sales tax
group, the application calculates from that configured group and preserves the
selected treatment in the document's tax-line snapshots. If there is no
matching group, existing built-in rate fallback behavior remains available.
This is not a determination of place of supply or an official rate catalogue.

Québec remains the default company province. Other provinces can be represented
with company-configured tax items and agencies, but configuration does not
validate a company's registration obligations or establish that a tax
treatment is legally correct. Companies must confirm their registrations,
rates, and filing requirements with current official guidance or a qualified
accounting or tax professional.

The application supports CAD only. Taxes not classified as GST/TPS, HST/TVH,
or QST/TVQ are treated as other taxes in component totals; configured agencies
and return-line mappings can still be used by generic tax reports. Generic
reports are not statutory provincial forms.

Tax periods and reporting ranges are entered manually; the application does
not schedule monthly or quarterly periods or determine statutory due dates.
The tax return PDF and posted journal are internal accounting records, not an
electronic submission or proof of filing with an agency. Payments and refunds
can be recorded in partial settlements with dates and posted journals. Agency
electronic filing and corporate income-tax (T2) returns are not supported.

## Explicitly out of scope

- Application-maintained provincial tax rates or legal rules.
- Automatic tax determination by province, transaction type, or place of
  supply.
- A claim that company-configured tax rates or mappings are legally complete.
