-- Fictional venue plans for the demo. Only populate shows without a layout.
INSERT INTO inventory (show_id, unit, label, tier, price_paise)
SELECT s.id, n,
    CASE WHEN s.admission = 'GENERAL' THEN 'GA-' || n
         ELSE chr(65 + (n - 1) / 10) || ((n - 1) % 10 + 1) END,
    CASE WHEN s.admission = 'GENERAL' THEN 'General admission'
         WHEN n <= 30 THEN 'Standard' WHEN n <= 60 THEN 'Comfort' ELSE 'Premium' END,
    s.price_paise + CASE WHEN s.admission = 'GENERAL' OR n <= 30 THEN 0
                         WHEN n <= 60 THEN 5000 ELSE 10000 END
FROM shows s
CROSS JOIN LATERAL generate_series(1, CASE WHEN s.admission = 'RESERVED' THEN 80
    WHEN s.event_slug = 'clay' THEN 24 ELSE 120 END) AS units(n)
WHERE NOT EXISTS (SELECT 1 FROM inventory i WHERE i.show_id = s.id);
