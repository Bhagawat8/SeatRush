-- Backfill center aisle on legacy 10-seat reserved layouts created before V7.
UPDATE venues SET aisle_after = 5
WHERE row_width = 10 AND aisle_after = 0
  AND EXISTS (SELECT 1 FROM shows s WHERE s.venue_id = venues.id AND s.admission = 'RESERVED');

UPDATE inventory i SET aisle_before = true
FROM shows s JOIN venues v ON v.id = s.venue_id
WHERE i.show_id = s.id AND s.admission = 'RESERVED'
  AND v.row_width = 10 AND v.aisle_after = 5
  AND ((i.unit - 1) % 10) = 5
  AND NOT EXISTS (SELECT 1 FROM inventory existing WHERE existing.show_id = s.id AND existing.aisle_before);
