-- V8: Currencies typed in lowercase would get their own totals. New ones are saved in uppercase.
UPDATE account SET currency = UPPER(currency);
UPDATE financial_record SET currency = UPPER(currency);
