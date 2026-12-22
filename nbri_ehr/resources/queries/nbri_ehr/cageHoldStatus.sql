/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

-- One row per cage in an active hold; the trigger keeps a cage to one hold at a time, so location is unique.
SELECT
    l.primaryCage AS location,
    l.holdCage AS heldWith,
    l.primaryCage AS spaceUnit,
    'Held (primary)' AS holdStatus,
    FALSE AS secondary
FROM nbri_ehr.cageHolds l
WHERE l.date <= NOW() AND (l.enddate IS NULL OR l.enddate > NOW())

UNION ALL

SELECT
    l.holdCage AS location,
    l.primaryCage AS heldWith,
    l.primaryCage AS spaceUnit,
    'On hold (no new animals)' AS holdStatus,
    TRUE AS secondary
FROM nbri_ehr.cageHolds l
WHERE l.date <= NOW() AND (l.enddate IS NULL OR l.enddate > NOW())
