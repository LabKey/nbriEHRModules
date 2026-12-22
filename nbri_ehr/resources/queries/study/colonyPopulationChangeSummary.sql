/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
    t.*,
    COALESCE((t.Arrivals + t.Births), 0) as GrossIncoming,
    COALESCE((t.Departures + t.Deaths), 0) as GrossOutgoing,
    COALESCE((t.Arrivals + t.Births - t.Departures - t.Deaths), 0) as NetChange
FROM
    (
    SELECT
        cps.species,
        cps.StartDate,
        cps.EndDate,
        cps.Area,
        cps.Building,
        COALESCE(cps."Births::total", 0) as Births,
        COALESCE(cps."Arrivals::total", 0) as Arrivals,
        COALESCE(cps."Deaths::total", 0) as Deaths,
        COALESCE(cps."Departures::total", 0) as Departures,
        COALESCE(cps."Stillborn::total", 0) as Stillborn
    FROM
    (
        SELECT COUNT(c.Id) as total,
               c.Category,
               c.species,
               c.StartDate,
               c.EndDate,
               c.Area,
               c.Building
        FROM colonyPopulationChangeBySpecies c
        GROUP BY c.Category, c.species, c.StartDate, c.EndDate, c.Area, c.Building
            PIVOT total by Category IN ('Arrivals', 'Births', 'Deaths', 'Departures', 'Stillborn')
    ) cps
) t