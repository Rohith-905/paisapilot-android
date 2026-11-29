# Architecture
Compose observes state from a Hilt-injected ViewModel and Room through Flow. Room owns the ledger and financial management records. DataStore stores UI preferences and opt-in flags. Ingestion maps supported sources to normalized candidates without keeping raw message bodies. Integer paise eliminate floating-point rounding in balances. Credit cards use signed balances with debt represented as negative. Transfers post both legs in one ledger row.

## Ledger and automation
Each transaction records a positive amount and a type. For transfers, the source and destination accounts receive opposite postings within one row. The monthly totals exclude transfers, cash withdrawals, card repayments, investment contributions and movements of loan principal tracked as borrowing or lending. Refunds reduce spending. Card purchases reduce the signed card balance and count as an expense. EMI payments entered as loan payments count as cash expenses because the app does not split principal and interest.

Validated alerts carry normalized transaction fields. Successful alerts with a unique masked account and reference can be posted automatically. Transfers, ATM withdrawals, refunds, missing references, and cross-source matches with only a merchant and nearby timestamp use the review inbox. Exact references are compared within the same account, amount and direction. Merchant correction rules are matched before keyword rules.

## Local operations
Room v2 adds nullable reported bank balances and their timestamps. Migrations preserve opening balances and transactions. Account removal checks both source and destination postings inside the same transaction. Backup files contain a versioned encrypted data snapshot. Restore validates parsed rows before replacing financial records in a Room transaction, then applies local preferences. Export uses the Storage Access Framework or a temporary FileProvider URI.

## Planning
The budget cycle starts on the chosen reset day or the last day of a shorter month. Safe-to-spend reserves due bills and the savings target from available liquid funds before comparing against the unspent budget. Financial health awards 40 points for budget adherence, 40 for savings rate and 20 for recorded debt payments. The indicators use local records and show unavailable values when their required inputs are missing.
