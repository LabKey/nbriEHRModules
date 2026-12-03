/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
a.Id,
a.date,
a.runid.tissue as tissue,
a.microbe,
a.antibiotic,
a.result,
a.remark,
a.taskid,
a.requestid,
a.performedby

FROM study."Antibiotic Sensitivity" a