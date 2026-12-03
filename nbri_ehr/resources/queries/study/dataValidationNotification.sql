/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
-- Alive animals without exactly one active protocol assignment, project assignment, and housing record.
-- group_concat is not DISTINCT so a duplicated assignment still shows twice.
-- group_concat skips NULLs, so each value falls back to keep every counted row listed.
SELECT
  d.Id,
  d.species.common_name AS species,
  COALESCE(pa.total, 0) AS protocolCount,
  pa.protocols,
  CASE WHEN COALESCE(pa.total, 0) <> 1 THEN TRUE ELSE FALSE END AS protocolsFlagged,
  COALESCE(a.total, 0) AS projectCount,
  a.projects,
  CASE WHEN COALESCE(a.total, 0) <> 1 THEN TRUE ELSE FALSE END AS projectsFlagged,
  COALESCE(h.total, 0) AS housingCount,
  h.locations,
  CASE WHEN COALESCE(h.total, 0) <> 1 THEN TRUE ELSE FALSE END AS housingFlagged

FROM study.demographics d

LEFT JOIN (
  SELECT pa.Id, COUNT(*) AS total, cast(group_concat(COALESCE(pa.protocol.displayName, pa.protocol), ', ') AS varchar) AS protocols
  FROM study.protocolAssignment pa
  -- NBRI's protocolAssignment isActive ignores start date, so a pending transfer would count as a second protocol
  WHERE pa.isActive = true AND pa.date <= now() AND pa.qcstate.publicdata = true
  GROUP BY pa.Id
) pa ON pa.Id = d.Id

LEFT JOIN (
  SELECT a.Id, COUNT(*) AS total, cast(group_concat(COALESCE(a.project.name, CAST(a.project AS VARCHAR)), ', ') AS varchar) AS projects
  FROM study.assignment a
  WHERE a.isActive = true AND a.qcstate.publicdata = true
  GROUP BY a.Id
) a ON a.Id = d.Id

LEFT JOIN (
  SELECT h.Id, COUNT(*) AS total, cast(group_concat(COALESCE(h.cage, 'No location'), ', ') AS varchar) AS locations
  FROM study.housing h
  WHERE h.isActive = true AND h.qcstate.publicdata = true
  GROUP BY h.Id
) h ON h.Id = d.Id

WHERE d.calculated_status = 'Alive'
  AND (COALESCE(pa.total, 0) <> 1 OR COALESCE(a.total, 0) <> 1 OR COALESCE(h.total, 0) <> 1)
