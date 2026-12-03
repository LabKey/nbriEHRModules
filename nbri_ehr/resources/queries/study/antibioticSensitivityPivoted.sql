/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
select

a.id,
a.date,
a.runId,
cast(a.runid.tissue as varchar(300)) as tissue,
a.microbe,
a.antibiotic,
GROUP_CONCAT(DISTINCT a.result) as results

from study."Antibiotic Sensitivity" a
group by a.id, a.date, a.runId, a.runid.tissue, a.microbe, a.antibiotic

pivot results by antibiotic
