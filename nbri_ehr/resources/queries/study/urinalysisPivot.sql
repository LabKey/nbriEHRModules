/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
pvt.*,
grp.remark
FROM
  (SELECT
    b.id,
    b.date,
    b.collectionmethod,
    b.testId,
    b.runId @hidden,
    group_concat(b.result) as results,
    group_concat(DISTINCT b.status) as status,
    group_concat(DISTINCT b.range) as range,
    b.qcstate @hidden

    FROM (

      SELECT
        b.id,
        b.date,
        b.testId,
        coalesce(b.runId, b.objectid) as runId,
        b.remark,
        b.runid.collectionmethod,
        b.result,
        b.refRange.status as status,
        CASE WHEN b.refRange.range IS NULL THEN NULL ELSE b.refRange.range || CASE WHEN COALESCE(b.units, b.testId.units) = '%' THEN '%' ELSE COALESCE(' ' || COALESCE(b.units, b.testId.units), '') END END as range,
        b.qcstate
      FROM study."Urinalysis Results" b
      WHERE b.testId.includeInPanel = true
      ) b

    GROUP BY b.id, b.date, b.runId, b.testId, b.collectionmethod, b.qcstate
    PIVOT results, status, range BY testId IN (select testid from ehr_lookups.urinalysis_tests t WHERE t.includeInPanel = true order by sort_order)
    ) pvt

  LEFT OUTER JOIN

   (SELECT
    b.id,
    b.date,
    b.collectionmethod,
    b.runId,
    group_concat(distinct b.remark, chr(10)) as remark,
    b.qcstate

    FROM (

      SELECT
        b.id,
        b.date,
        coalesce(b.runId, b.objectid) as runId,
        b.remark,
        b.runid.collectionmethod,
        b.qcstate
      FROM study."Urinalysis Results" b
      WHERE b.testId.includeInPanel = true
      ) b

    GROUP BY b.id, b.date, b.runId, b.collectionmethod, b.qcstate
    ) grp

  ON pvt.id = grp.id AND pvt.date = grp.date  AND pvt.runId = grp.runId AND (pvt.collectionmethod = grp.collectionmethod OR (pvt.collectionmethod IS NULL AND grp.collectionmethod IS NULL)) AND (pvt.qcstate = grp.qcstate OR (pvt.qcstate IS NULL AND grp.qcstate IS NULL))
