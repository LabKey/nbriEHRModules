/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

SELECT
    c.*
FROM study.cageSizeReqsToday c
WHERE c.sqFtSurplus < 0 OR c.heightSurplus < 0
