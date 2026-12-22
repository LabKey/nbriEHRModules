/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

-- a stillbirth's Id may have no demographics record, so fall back to the dam's species
SELECT
    col.*,
    COALESCE(dem.species, dam.species) || ' - ' || COALESCE(dem.gender.meaning, 'Unknown') AS species
FROM colonyPopulationChange col
LEFT JOIN study.Demographics dem ON col.id = dem.id
LEFT JOIN study.Demographics dam ON col.damId = dam.id
