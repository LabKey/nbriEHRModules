/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
  pivot_.*,
  grp.remark,
  grp.runRemark
FROM
(SELECT
  b.runId,
  b.Id,
  b.date,
  b.method,
  b.performedby,
  b.reviewedBy,
  b.testId,
  group_concat(b.result) as results,
  group_concat(DISTINCT b.status) as status,
  group_concat(DISTINCT b.range) as range,
  b.qcstate @hidden
  FROM (

    SELECT
      b.Id,
      b.date,
      b.testId,
      coalesce(b.runId, b.objectid) as runId,
      b.runid.method as method,
      b.performedby,
      b.reviewedBy,
      b.remark,
      b.runId.remark as runRemark,
      b.resultoorindicator,
      CASE
      WHEN b.result IS NULL THEN  b.qualresult
        ELSE CAST(CAST(b.result AS float) AS VARCHAR)
      END as result,
      b.refRange.status as status,
      CASE WHEN b.refRange.range IS NULL THEN NULL ELSE b.refRange.range || CASE WHEN COALESCE(b.units, b.testId.units) = '%' THEN '%' ELSE COALESCE(' ' || COALESCE(b.units, b.testId.units), '') END END as range,
    b.qcstate
    FROM study.chemistryResults b
    WHERE b.testId.includeInPanel = true

    ) b

  GROUP BY b.runid,b.id, b.date, b.testId, b.method, b.performedby, b.reviewedBy, b.qcstate
  PIVOT results, status, range BY testId IN (select testid from ehr_lookups.chemistry_tests t WHERE t.includeInPanel = true order by sort_order)) pivot_

LEFT OUTER JOIN

(SELECT
  group_concat(distinct d.remark, chr(10)) as remark,
  group_concat(distinct d.runRemark, chr(10)) as runRemark,
  d.runid,d.id, d.date, d.method

  FROM (

    SELECT
      d.Id,
      d.date,
      coalesce(d.runId, d.objectid) as runId,
      d.runid.method as method,
      d.remark,
      d.runId.remark as runRemark,
      d.resultoorindicator,
      CASE
      WHEN d.result IS NULL THEN  d.qualresult
        ELSE CAST(CAST(d.result AS float) AS VARCHAR)
      END as result
    FROM study.chemistryResults d
    WHERE d.testId.includeInPanel = true

    ) d

  GROUP BY d.runid,d.id, d.date, d.method) grp

ON pivot_.runId = grp.runId AND pivot_.id = grp.id AND pivot_.date = grp.date AND pivot_.method = grp.method

