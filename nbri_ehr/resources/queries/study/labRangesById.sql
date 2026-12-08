/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

SELECT d.Id,
       d.gender as animalSex,
       r.test,
       r.species,
       r.gender as testSex,
       r.age_class,
       r.ref_range_min,
       r.ref_range_max,
FROM ehr_lookups.lab_test_range r
         INNER JOIN study.demographics d ON r.species = d.species AND r.gender.meaning = 'Male' AND d.gender.meaning = 'Male'

UNION

SELECT d.Id,
       d.gender as animalSex,
       r.test,
       r.species,
       r.gender as testSex,
       r.age_class,
       r.ref_range_min,
       r.ref_range_max,
FROM ehr_lookups.lab_test_range r
         INNER JOIN study.demographics d ON r.species = d.species AND d.gender.meaning != 'Male' AND r.gender.meaning = 'Female'
-- default unknown and intersex genders to female test ranges