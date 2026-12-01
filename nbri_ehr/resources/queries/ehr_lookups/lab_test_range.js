/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

var LABKEY = require("labkey");

var triggerHelper = new org.labkey.nbri_ehr.query.NBRI_EHRTriggerHelper(LABKEY.Security.currentUser.id, LABKEY.Security.currentContainer.id);

function afterUpdate(helper, scriptErrors, row, oldRow) {
    triggerHelper.clearLabResultCache();
}

function afterInsert(helper, scriptErrors, row, oldRow) {
    triggerHelper.clearLabResultCache();
}

function afterDelete(helper, scriptErrors, row, oldRow) {
    triggerHelper.clearLabResultCache();
}