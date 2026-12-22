/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

-- Each cage is its own space unless an active cage hold joins it to another: dividers never join cages, and pens
-- (no cage) are out of scope. Both cages of a hold report the pair's space and requirements, but each lists only its own animals.
WITH cageSize AS (
    SELECT
        cg.location,
        cg.room,
        cg.cage,
        cg.cage_type,
        -- Recorded sq ft wins: modified cages span several floor surfaces that length x width can't describe.
        COALESCE(ct.sqft, ROUND(ct.length * ct.width / 144, 2)) AS sqFt,
        ct.height
    FROM ehr_lookups.cage cg
    LEFT JOIN ehr_lookups.cage_type ct ON ct.cagetype = cg.cage_type
    WHERE cg.cage IS NOT NULL
),
spaceUnit AS (
    SELECT
        cs.location,
        COALESCE(ls.spaceUnit, cs.location) AS unit,
        ls.heldWith,
        ls.holdStatus,
        ls.secondary
    FROM cageSize cs
    LEFT JOIN nbri_ehr.cageHoldStatus ls ON ls.location = cs.location
),
-- A pair is as tall as its taller cage.
unitSize AS (
    SELECT
        su.unit,
        SUM(cs.sqFt) AS sqFt,
        MAX(cs.height) AS height
    FROM spaceUnit su
    JOIN cageSize cs ON cs.location = su.location
    GROUP BY su.unit
),
unitOccupants AS (
    SELECT
        su.unit,
        COUNT(DISTINCT h.Id) AS unitAnimals,
        ROUND(SUM(h.Id.CageClass.ReqSqFt), 2) AS totalRequiredSqFt,
        MAX(h.Id.CageClass.ReqHeight) AS maxRequiredHeight
    FROM study.housing h
    JOIN spaceUnit su ON su.location = h.cage
    WHERE h.isActive = true AND h.qcstate.publicdata = true
    GROUP BY su.unit
),
cageOccupants AS (
    SELECT
        h.cage AS location,
        COUNT(DISTINCT h.Id) AS TotalAnimals,
        GROUP_CONCAT(DISTINCT h.Id, chr(10)) AS animals
    FROM study.housing h
    WHERE h.isActive = true AND h.qcstate.publicdata = true
    GROUP BY h.cage
)
SELECT
    c.location,
    c.room,
    c.cage,
    c.cage_type,
    c.heldWith,
    c.holdStatus,
    c.cageSqFt,
    -- The pair's area is counted once, on the primary cage.
    CASE WHEN c.secondary = true THEN NULL ELSE c.cageSqFt END AS effectiveSqFt,
    c.cageHeight,
    c.cageCuFt,
    COALESCE(co.TotalAnimals, 0) AS TotalAnimals,
    co.animals,
    COALESCE(o.totalRequiredSqFt, 0) AS totalRequiredSqFt,
    COALESCE(o.maxRequiredHeight, 0) AS maxRequiredHeight,
    ROUND(c.cageSqFt - COALESCE(o.totalRequiredSqFt, 0), 2) AS sqFtSurplus,
    ROUND(c.cageHeight - COALESCE(o.maxRequiredHeight, 0), 2) AS heightSurplus,
    -- Per-animal figures share the pair's space among every animal in either cage.
    CASE WHEN o.unitAnimals > 0 THEN ROUND(c.cageSqFt / o.unitAnimals, 2) END AS sqFtPerAnimal,
    CASE WHEN c.cageSqFt > 0 THEN ROUND(COALESCE(o.unitAnimals, 0) / c.cageSqFt, 3) END AS animalsPerSqFt,
    CASE WHEN o.unitAnimals > 0 THEN ROUND(c.cageCuFt / o.unitAnimals, 2) END AS cuFtPerAnimal,
    CASE WHEN c.cageCuFt > 0 THEN ROUND(COALESCE(o.unitAnimals, 0) / c.cageCuFt, 3) END AS animalsPerCuFt
FROM (
    SELECT
        cs.location,
        cs.room,
        cs.cage,
        cs.cage_type,
        su.unit,
        su.heldWith,
        su.holdStatus,
        su.secondary,
        us.sqFt AS cageSqFt,
        us.height AS cageHeight,
        -- sq ft x in / 12 = cu ft; null when area or height is missing.
        ROUND(us.sqFt * us.height / 12, 2) AS cageCuFt
    FROM cageSize cs
    JOIN spaceUnit su ON su.location = cs.location
    JOIN unitSize us ON us.unit = su.unit
) c
LEFT JOIN unitOccupants o ON o.unit = c.unit
LEFT JOIN cageOccupants co ON co.location = c.location
