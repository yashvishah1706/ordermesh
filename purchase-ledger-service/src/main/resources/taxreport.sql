-- Tax reporting system: tax collected per country per month, for filings.
CREATE TABLE IF NOT EXISTS tax_collected (
  month date NOT NULL, country char(2) NOT NULL, currency char(3) NOT NULL,
  taxable_minor bigint NOT NULL, tax_minor bigint NOT NULL, PRIMARY KEY (month, country, currency));
CREATE TABLE IF NOT EXISTS applied (purchase_id bigint PRIMARY KEY, at timestamptz NOT NULL DEFAULT now());
