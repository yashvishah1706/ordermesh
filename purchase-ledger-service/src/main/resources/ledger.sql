CREATE TABLE IF NOT EXISTS tax_rule (
  id bigserial PRIMARY KEY, country char(2) NOT NULL, category text NOT NULL,
  rate_bp int NOT NULL CHECK (rate_bp BETWEEN 0 AND 10000), inclusive boolean NOT NULL,
  effective_from date NOT NULL, effective_to date, note text,
  UNIQUE (country, category, effective_from), CHECK (effective_to IS NULL OR effective_to > effective_from));
CREATE TABLE IF NOT EXISTS subscription (
  id bigserial PRIMARY KEY, account text NOT NULL, country char(2) NOT NULL, currency char(3) NOT NULL, category text NOT NULL,
  product text NOT NULL, price_minor bigint NOT NULL CHECK (price_minor > 0), period_days int NOT NULL CHECK (period_days > 0),
  status text NOT NULL CHECK (status IN ('ACTIVE', 'CANCELLED')), started_at timestamptz NOT NULL,
  next_renewal_at timestamptz NOT NULL, renewals int NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS purchase (
  id bigserial PRIMARY KEY, idem_key text NOT NULL UNIQUE, account text NOT NULL, country char(2) NOT NULL, currency char(3) NOT NULL,
  category text NOT NULL, product text NOT NULL,
  kind text NOT NULL CHECK (kind IN ('ONE_TIME', 'SUB_START', 'RENEWAL', 'REFUND')),
  net_minor bigint NOT NULL, tax_minor bigint NOT NULL, gross_minor bigint NOT NULL, CHECK (net_minor + tax_minor = gross_minor),
  tax_rule_id bigint REFERENCES tax_rule, refund_of bigint REFERENCES purchase, subscription_id bigint REFERENCES subscription,
  occurred_at timestamptz NOT NULL);
CREATE INDEX IF NOT EXISTS purchase_refund_of ON purchase (refund_of) WHERE refund_of IS NOT NULL;
-- Double entry: every purchase's lines sum to zero (cash is +, revenue and tax owed are -).
CREATE TABLE IF NOT EXISTS journal (
  id bigserial PRIMARY KEY, purchase_id bigint NOT NULL REFERENCES purchase, account_code text NOT NULL,
  currency char(3) NOT NULL, amount_minor bigint NOT NULL);
CREATE INDEX IF NOT EXISTS journal_purchase ON journal (purchase_id);
CREATE TABLE IF NOT EXISTS outbox (
  id bigserial PRIMARY KEY, topic text NOT NULL, msg_key text NOT NULL, payload text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(), sent_at timestamptz);
CREATE INDEX IF NOT EXISTS outbox_unsent ON outbox (id) WHERE sent_at IS NULL;
