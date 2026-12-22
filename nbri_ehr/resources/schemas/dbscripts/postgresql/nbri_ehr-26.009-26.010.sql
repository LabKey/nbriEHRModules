/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

-- Two cages held together as one space; the hold cage takes no new animals while held.
CREATE TABLE nbri_ehr.cageHolds
(
    rowid               SERIAL NOT NULL,
    room                VARCHAR(100),
    primaryCage         VARCHAR(100) NOT NULL,
    holdCage            VARCHAR(100) NOT NULL,
    date                TIMESTAMP NOT NULL,
    enddate             TIMESTAMP,
    remark              VARCHAR(4000),
    Container           entityId NOT NULL,
    Created             TIMESTAMP,
    CreatedBy           USERID,
    Modified            TIMESTAMP,
    ModifiedBy          USERID,
    CONSTRAINT PK_CAGEHOLDS PRIMARY KEY (rowid),
    CONSTRAINT FK_CAGEHOLDS_Container FOREIGN KEY (Container) REFERENCES core.Containers (EntityId)
);
CREATE INDEX IX_Nbri_Ehr_CageHolds_PrimaryCage ON nbri_ehr.cageHolds (Container, primaryCage);
CREATE INDEX IX_Nbri_Ehr_CageHolds_HoldCage ON nbri_ehr.cageHolds (Container, holdCage);
