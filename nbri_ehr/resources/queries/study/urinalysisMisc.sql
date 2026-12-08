/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
  b.Id,
  b.date,
  b.testid,

  b.resultOORIndicator,
  b.result,
  b.qualresult,
  b.units,
  b.remark,
  b.qcstate,
  b.runId,
  b.taskid
FROM study."Urinalysis Results" b

WHERE (b.testId.includeInPanel = false or b.testId.includeInPanel IS NULL) and b.qcstate.publicdata = true

