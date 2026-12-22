CREATE TABLE spring_session (
 primary_id char(36) PRIMARY KEY, session_id char(36) NOT NULL UNIQUE, creation_time bigint NOT NULL,
 last_access_time bigint NOT NULL, max_inactive_interval integer NOT NULL, expiry_time bigint NOT NULL,
 principal_name varchar(254)
);
CREATE INDEX sessions_by_expiry ON spring_session(expiry_time);
CREATE INDEX sessions_by_user ON spring_session(principal_name);
CREATE TABLE spring_session_attributes (
 session_primary_id char(36) NOT NULL REFERENCES spring_session(primary_id) ON DELETE CASCADE,
 attribute_name varchar(200) NOT NULL, attribute_bytes bytea NOT NULL,
 PRIMARY KEY(session_primary_id,attribute_name)
);
ALTER TABLE accounts ADD COLUMN display_name varchar(80) NOT NULL DEFAULT '',
 ADD COLUMN phone varchar(20) NOT NULL DEFAULT '', ADD COLUMN verified boolean NOT NULL DEFAULT false,
 ADD COLUMN role text NOT NULL DEFAULT 'USER' CHECK(role IN ('USER','ORGANIZER','ADMIN','STAFF')),
 ADD COLUMN demo boolean NOT NULL DEFAULT false, ADD COLUMN disabled boolean NOT NULL DEFAULT false;
CREATE TABLE account_links(
 account_id bigint REFERENCES accounts(id) ON DELETE CASCADE, purpose text NOT NULL,
 digest bytea UNIQUE NOT NULL, expires_at timestamptz NOT NULL, PRIMARY KEY(account_id,purpose)
);
CREATE TABLE covers(id uuid PRIMARY KEY DEFAULT gen_random_uuid(), jpeg bytea NOT NULL);
ALTER TABLE venues ADD COLUMN row_width integer NOT NULL DEFAULT 10 CHECK(row_width BETWEEN 4 AND 24),
 ADD COLUMN aisle_after integer NOT NULL DEFAULT 0 CHECK(aisle_after>=0 AND aisle_after<row_width);
ALTER TABLE inventory ADD COLUMN aisle_before boolean NOT NULL DEFAULT false,
 ADD COLUMN center_offset integer NOT NULL DEFAULT 0, ADD COLUMN accessible boolean NOT NULL DEFAULT false,
 ADD COLUMN demo_sold boolean NOT NULL DEFAULT false;

CREATE FUNCTION row_letters(n integer) RETURNS text LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE letters text := '';
BEGIN
 WHILE n>0 LOOP
  n := n-1;
  letters := chr(65+n%26)||letters;
  n := n/26;
 END LOOP;
 RETURN letters;
END $$;

CREATE FUNCTION build_inventory(slot bigint, capacity integer, width integer, aisle integer, sample_pct integer)
RETURNS void LANGUAGE sql AS $$
 INSERT INTO inventory(show_id,unit,label,tier,price_paise,aisle_before,center_offset,accessible,demo_sold)
 SELECT slot,n,CASE WHEN ga THEN 'GA-'||n ELSE row_letters(r)||c END,
  CASE WHEN ga THEN 'General admission'
       WHEN presentation='Stadium' THEN CASE WHEN r<=10 THEN 'East stand' WHEN r<=20 THEN 'West stand' ELSE 'Club stand' END
       WHEN r<=3 THEN 'Standard' WHEN r<=6 THEN 'Comfort' ELSE 'Premium' END,
  price_paise + CASE WHEN ga THEN 0 WHEN presentation='Stadium' THEN LEAST((r-1)/10,2)*15000
     WHEN r<=3 THEN 0 WHEN r<=6 THEN 5000 ELSE 10000 END,
  NOT ga AND aisle>0 AND c=aisle+1, CASE WHEN ga THEN 0 ELSE 2*c-width-1 END,
  NOT ga AND r=1 AND c IN (1,width),
  sample_pct>0 AND n>CASE WHEN sample_pct>90 THEN 2 ELSE 6 END
    AND (n*37+slot*17)%100 < sample_pct
 FROM (SELECT s.price_paise,s.presentation,s.admission='GENERAL' AS ga,n,1+(n-1)/width AS r,1+(n-1)%width AS c
  FROM shows s CROSS JOIN generate_series(1,capacity) AS n WHERE s.id=slot) layout
$$;
UPDATE inventory i SET center_offset=2*((unit-1)%10+1)-11,accessible=unit IN (1,10)
 FROM shows s WHERE s.id=i.show_id AND s.admission='RESERVED';
CREATE TABLE coupons(
 code varchar(24) PRIMARY KEY, percent_off int NOT NULL CHECK(percent_off BETWEEN 1 AND 90),
 minimum_paise bigint NOT NULL CHECK(minimum_paise>=0), expires_at timestamptz NOT NULL,
 usage_limit int NOT NULL CHECK(usage_limit>0)
);
INSERT INTO coupons VALUES ('RUSH10',10,1000,now()+interval '1 year',10000),
 ('STAGE15',15,100000,now()+interval '90 days',500);
ALTER TABLE checkouts ADD COLUMN coupon varchar(24) REFERENCES coupons(code);
CREATE INDEX coupon_usage ON checkouts(coupon) WHERE coupon IS NOT NULL;
