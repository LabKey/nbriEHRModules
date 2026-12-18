/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

SELECT
    h.Id,
    h.Id.Demographics.species,
    h.Id.MostRecentWeight.MostRecentWeight,
    h.Id.MostRecentWeight.DaysSinceWeight,
    h.Id.CageClass.ReqSqFt,
    h.Id.CageClass.ReqHeight,
    h.date,
    h.room,
    h.cage,
    h.qcstate,
    r.cage_type,
    r.heldWith,
    r.TotalAnimals,
    r.totalRequiredSqFt,
    r.cageSqFt,
    r.sqFtSurplus,
    r.maxRequiredHeight,
    r.cageHeight,
    r.heightSurplus,
    r.cageCuFt,
    r.cuFtPerAnimal
FROM housing h
JOIN ehr_lookups.cageRequirements r ON r.location = h.cage
WHERE h.isActive = true AND h.qcstate.publicdata = true
