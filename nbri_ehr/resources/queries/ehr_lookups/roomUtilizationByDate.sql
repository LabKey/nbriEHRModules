/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
PARAMETERS (censusDate TIMESTAMP)

SELECT
    h.id.Demographics.species,
    h.id.Demographics.gender,
    r.room,
    count(DISTINCT h.id) as TotalAnimals
FROM ehr_lookups.rooms r
         LEFT JOIN study.housing h
                   ON r.room = h.room AND h.qcstate.publicdata = true
WHERE CAST(h.date AS DATE) <= CAST(censusDate AS DATE)
  AND (h.enddate IS NULL OR CAST(h.enddate AS DATE) > CAST(censusDate AS DATE))

GROUP BY r.room, h.id.Demographics.species, h.id.Demographics.gender