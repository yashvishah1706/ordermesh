-- Sales reporting system: daily sales by country and product category.
CREATE TABLE IF NOT EXISTS daily_sales (
  day date NOT NULL, country char(2) NOT NULL, category text NOT NULL, currency char(3) NOT NULL,
  units int NOT NULL, net_minor bigint NOT NULL, gross_minor bigint NOT NULL, PRIMARY KEY (day, country, category, currency));
CREATE TABLE IF NOT EXISTS applied (purchase_id bigint PRIMARY KEY, at timestamptz NOT NULL DEFAULT now());
