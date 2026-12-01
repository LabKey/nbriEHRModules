/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

-- Each cage is its own space: dividers never join cages, and pens (no cage) are out of scope.
SELECT
    c.location,
    c.room,
    c.cage,
    c.cage_type,
    c.cageSqFt,
    c.cageHeight,
    c.cageCuFt,
    COALESCE(o.TotalAnimals, 0) AS TotalAnimals,
    o.animals,
    COALESCE(o.totalRequiredSqFt, 0) AS totalRequiredSqFt,
    COALESCE(o.maxRequiredHeight, 0) AS maxRequiredHeight,
    ROUND(c.cageSqFt - COALESCE(o.totalRequiredSqFt, 0), 2) AS sqFtSurplus,
    ROUND(c.cageHeight - COALESCE(o.maxRequiredHeight, 0), 2) AS heightSurplus,
    CASE WHEN o.TotalAnimals > 0 THEN ROUND(c.cageSqFt / o.TotalAnimals, 2) END AS sqFtPerAnimal,
    CASE WHEN c.cageSqFt > 0 THEN ROUND(COALESCE(o.TotalAnimals, 0) / c.cageSqFt, 3) END AS animalsPerSqFt,
    CASE WHEN o.TotalAnimals > 0 THEN ROUND(c.cageCuFt / o.TotalAnimals, 2) END AS cuFtPerAnimal,
    CASE WHEN c.cageCuFt > 0 THEN ROUND(COALESCE(o.TotalAnimals, 0) / c.cageCuFt, 3) END AS animalsPerCuFt
FROM (
    SELECT
        a.*,
        -- sq ft x in / 12 = cu ft; null when area or height is missing.
        ROUND(a.cageSqFt * a.cageHeight / 12, 2) AS cageCuFt
    FROM (
        SELECT
            cg.location,
            cg.room,
            cg.cage,
            cg.cage_type,
            -- Recorded sq ft wins: modified cages span several floor surfaces that length x width can't describe.
            COALESCE(ct.sqft, ROUND(ct.length * ct.width / 144, 2)) AS cageSqFt,
            ct.height AS cageHeight
        FROM ehr_lookups.cage cg
        LEFT JOIN ehr_lookups.cage_type ct ON ct.cagetype = cg.cage_type
        WHERE cg.cage IS NOT NULL
    ) a
) c
LEFT JOIN (
    SELECT
        h.cage,
        COUNT(DISTINCT h.Id) AS TotalAnimals,
        GROUP_CONCAT(DISTINCT h.Id, chr(10)) AS animals,
        ROUND(SUM(h.Id.CageClass.ReqSqFt), 2) AS totalRequiredSqFt,
        MAX(h.Id.CageClass.ReqHeight) AS maxRequiredHeight
    FROM study.housing h
    WHERE h.isActive = true AND h.qcstate.publicdata = true
    GROUP BY h.cage
) o ON o.cage = c.location
