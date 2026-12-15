/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
pvt.*,
grp.servicerequested,
grp.remark,
grp.runRemark
FROM
(SELECT
  b.id,
  b.date,
  b.method,
  b.performedby,
  b.reviewedBy,
  b.testId,
  b.runId,
  group_concat(b.result) as results,
  group_concat(DISTINCT b.status) as status,
  group_concat(DISTINCT b.range) as range,
  b.qcstate @hidden

  FROM (

  SELECT
    b.id,
    b.date,
    b.testId,
    b.runid.method as method,
    b.performedby as performedby,
    b.reviewedBy,
    coalesce(b.runId, b.objectid) as runId,
    CASE
    WHEN b.result IS NULL THEN  b.qualresult
      ELSE CAST(CAST(b.result AS float) AS VARCHAR)
    END as result,
    b.refRange.status as status,
    CASE WHEN b.refRange.range IS NULL THEN NULL ELSE b.refRange.range || CASE WHEN COALESCE(b.units, b.testId.units) = '%' THEN '%' ELSE COALESCE(' ' || COALESCE(b.units, b.testId.units), '') END END as range,
    b.qcstate
  FROM study.hematologyResults b
  WHERE b.testId.includeInPanel = true
  ) b

GROUP BY b.id, b.date, b.runId, b.testId, b.method, b.performedby, b.reviewedBy, b.qcstate
PIVOT results, status, range BY testId IN
(select testid from ehr_lookups.hematology_tests t WHERE t.includeInPanel = true  order by sort_order)) pvt

LEFT OUTER JOIN

(SELECT
  b.id,
  b.date,
  group_concat(distinct servicerequested, chr(10)) as servicerequested,
  b.runId,
  b.method,
  b.performedby,
  b.reviewedBy,
  group_concat(distinct b.remark, chr(10)) as remark,
  group_concat(distinct b.runRemark, chr(10)) as runRemark,
  b.qcstate

FROM (

  SELECT
    b.id,
    b.date,
    b.runid.method as method,
    b.performedby as performedby,
    b.reviewedBy,
    b.runid.servicerequested as servicerequested,
    coalesce(b.runId, b.objectid) as runId,
    b.remark,
    b.runId.remark as runRemark,
    b.qcstate,
  FROM study.hematologyResults b
  WHERE b.testId.includeInPanel = true
) b

GROUP BY b.id, b.date, b.runId, b.method, b.performedby, b.reviewedBy, b.qcstate) grp

ON pvt.id = grp.id AND pvt.date = grp.date AND pvt.runID = grp.runId AND (pvt.method = grp.method OR (pvt.method IS NULL AND grp.method IS NULL)) AND (pvt.performedby = grp.performedby OR (pvt.performedby IS NULL AND grp.performedby IS NULL))