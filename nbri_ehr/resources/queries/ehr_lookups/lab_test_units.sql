/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
  DISTINCT units as units

FROM ehr_lookups.lab_tests
WHERE units IS NOT NULL and units != ''

-- Add some legacy units
UNION
SELECT 'IU/L' as units
UNION
SELECT '10^3/uL' as units
UNION
SELECT '10^6/uL' as units
