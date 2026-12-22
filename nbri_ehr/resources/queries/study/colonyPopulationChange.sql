/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
PARAMETERS(StartDate TIMESTAMP, EndDate TIMESTAMP, Area VARCHAR DEFAULT 'All', Building VARCHAR DEFAULT 'All')

SELECT
    q.*,
    StartDate,
    EndDate,
    Area,
    Building
FROM
(
    SELECT
        T1.id,
        'Births' AS Category,
        T1.date,
        convert(year(T1.date), integer) AS Year,
        CAST(NULL AS VARCHAR) AS damId

    FROM study.Birth T1
    WHERE T1.date IS NOT NULL
      AND CAST(COALESCE(StartDate, '1900-01-01') as date) <= T1.date AND CAST(COALESCE(EndDate, curdate()) as date) >= CAST(T1.date as date)
      AND (Area = 'All' OR T1.housingAtTime.RoomAtTime.building.area = Area)
      AND (Building = 'All' OR T1.housingAtTime.RoomAtTime.building = Building)
      AND NOT EXISTS (SELECT 1 FROM study.Arrival arr WHERE arr.id = T1.id)  -- Exclude birth records from animals that arrived
      AND T1.qcstate.publicdata = true

    UNION ALL

    SELECT
        T2.id,
        'Arrivals' AS Category,
        T2.date,
        convert(year(T2.date), INTEGER) AS Year,
        CAST(NULL AS VARCHAR) AS damId

    FROM study.Arrival T2
    WHERE T2.date IS NOT NULL
      AND T2.qcstate.publicdata = true
      AND CAST(COALESCE(StartDate, '1900-01-01') as date) <= T2.date AND CAST(COALESCE(EndDate, curdate()) as date) >= CAST(T2.date as date)
      AND (Area = 'All' OR T2.housingAtTime.RoomAtTime.building.area = Area)
      AND (Building = 'All' OR T2.housingAtTime.RoomAtTime.building = Building)

    UNION ALL

    SELECT
        T3.id,
        'Departures' AS Category,
        T3.date,
        convert(year(T3.date), INTEGER) AS Year,
        CAST(NULL AS VARCHAR) AS damId

    FROM study.Departure T3
    WHERE T3.date IS NOT NULL
      AND T3.qcstate.publicdata = true
      AND CAST(COALESCE(StartDate, '1900-01-01') as date) <= T3.date AND CAST(COALESCE(EndDate, curdate()) as date) >= CAST(T3.date as date)
      -- a departure ends its housing at the departure time, which housingAtTime excludes
      AND ((Area = 'All' AND Building = 'All') OR EXISTS (
          SELECT 1 FROM study.housing h
          WHERE h.id = T3.id
            AND h.qcstate.publicdata = true
            AND h.date <= T3.date
            AND (h.enddate IS NULL OR h.enddate >= T3.date)
            AND (Area = 'All' OR h.room.building.area = Area)
            AND (Building = 'All' OR h.room.building = Building)))

    UNION ALL

    SELECT
        T4.id,
        'Deaths' AS Category,
        T4.date,
        convert(year(T4.date), INTEGER) AS Year,
        CAST(NULL AS VARCHAR) AS damId

    FROM study.Deaths T4
    WHERE T4.date IS NOT NULL
      AND CAST(COALESCE(StartDate, '1900-01-01') as date) <= T4.date AND CAST(COALESCE(EndDate, curdate()) as date) >= CAST(T4.date as date)
      AND (Area = 'All' OR T4.housingAtTime.RoomAtTime.building.area = Area)
      AND (Building = 'All' OR T4.housingAtTime.RoomAtTime.building = Building)
      AND T4.qcstate.publicdata = true

    UNION ALL

    -- every pregnancy outcome is a stillbirth, even the FX/ND outcomes born alive; area is the dam's room on the delivery date
    SELECT
        T5.id,
        'Stillborn' AS Category,
        T5.date,
        convert(year(T5.date), INTEGER) AS Year,
        COALESCE(T5.conceptId.Id, T5.id) AS damId

    FROM study.pregnancy T5
    WHERE T5.date IS NOT NULL
      AND CAST(COALESCE(StartDate, '1900-01-01') as date) <= T5.date AND CAST(COALESCE(EndDate, curdate()) as date) >= CAST(T5.date as date)
      AND ((Area = 'All' AND Building = 'All') OR EXISTS (
          SELECT 1 FROM study.housing h
          WHERE h.id = COALESCE(T5.conceptId.Id, T5.id)
            AND h.qcstate.publicdata = true
            AND CAST(h.date AS DATE) <= CAST(T5.date AS DATE)
            AND (h.enddate IS NULL OR CAST(h.enddate AS DATE) > CAST(T5.date AS DATE))
            AND (Area = 'All' OR h.room.building.area = Area)
            AND (Building = 'All' OR h.room.building = Building)))
      AND T5.qcstate.publicdata = true
) q