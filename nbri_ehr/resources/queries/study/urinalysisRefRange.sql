/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
SELECT
c.lsid,
c.id,
c.date,
c.gender,
c.species,
c.testId,
c.alertOnAbnormal,
c.alertOnAny,
c.result,
c.resultOORIndicator,
c.AgeAtTime,
r.ref_range_min,
r.ref_range_max,
cast(round(convert(r.ref_range_min, double), 2) as varchar) || '-' || cast(round(convert(r.ref_range_max, double), 2) as varchar) as range,
CASE
  WHEN c.result >= r.ref_range_min AND c.result <= r.ref_range_max
    THEN 'Normal'
  WHEN c.result < r.ref_range_min
    THEN 'Low'
  WHEN c.result > r.ref_range_max
    THEN 'High'
END as status,
c.remark,
ac.ageClass,
c.taskid,
c.qcstate

FROM (
    SELECT
    c.lsid,
    c.id.dataset.demographics.gender as gender,
    c.id.dataset.demographics.species as species,
    c.testId,
    c.testid.alertOnAbnormal as alertOnAbnormal,
    c.testid.alertOnAny as alertOnAny,
    c.result,
    c.resultOORIndicator,
    c.taskid,
    c.qcstate,
    c.id,
    c.date,
    c.remark,
    ROUND(CONVERT(age_in_months(c.id.dataset.demographics.birth, c.date), DOUBLE) / 12.0, 1) as ageAtTime
    FROM "Urinalysis Results" c
    WHERE c.qcstate.publicdata = true AND result is not null
) c
LEFT JOIN ehr_lookups.ageclass ac  ON c.ageAtTime >= ac."min" AND
  (c.ageAtTime < ac."max" OR ac."max" is null) AND
  c.species = ac.species

LEFT JOIN ehr_lookups.lab_test_range r ON (
  c.testId = r.test AND
  c.species = r.species AND
  ((c.gender.meaning = 'Male' AND r.gender.meaning = 'Male') OR (c.gender.meaning != 'Male' AND r.gender.meaning = 'Female')) AND
  r.type = 'Urinalysis'
)
