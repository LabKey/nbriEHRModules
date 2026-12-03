/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

require("ehr/triggers").initScript(this);

var triggerHelper = new org.labkey.nbri_ehr.query.NBRI_EHRTriggerHelper(LABKEY.Security.currentUser.id, LABKEY.Security.currentContainer.id);

function labTestCacheKey(test, species, gender) {
    return test + '|' + species + '|' + gender;
}

function onInit(event, helper){
    helper.setScriptOptions({
        removeTimeFromDate: false,
        allowDatesInDistantPast: true
    });

    helper.setErrorThreshold('ERROR');
}

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.BEFORE_UPSERT, 'study', 'hematologyResults', function(helper, scriptErrors, row, oldRow) {
    if (row.result === undefined && row.qualresult === undefined){
        EHR.Server.Utils.addError(scriptErrors, 'result', 'Must enter a result or qualitative result for - ' + row.testId + ' for animal ' + row.Id, 'ERROR');
        EHR.Server.Utils.addError(scriptErrors, 'qualresult', 'Must enter a result or qualitative result for - ' + row.testId + ' for animal ' + row.Id, 'ERROR');
    }

    var range = triggerHelper.getLabResultsForId(row.Id, row.testId);

    if (row.result != 'undefined' && !range) {
        EHR.Server.Utils.addError(scriptErrors, 'result', 'Animal ' + row.Id + ': Range not found for ' + row.testId, 'WARN');
    }
    if (row.result != 'undefined' && range && row.result < range.ref_range_min) {
        EHR.Server.Utils.addError(scriptErrors, 'result', 'Animal ' + row.Id + ': Value LOW out of range for ' + row.testId + '. Range minimum: ' + range.ref_range_min, 'WARN');
    }
    if (row.result != 'undefined' && range && row.result > range.ref_range_max) {
        EHR.Server.Utils.addError(scriptErrors, 'result', 'Animal ' + row.Id + ': Value HIGH out of range for ' + row.testId + '. Range maximum: ' + range.ref_range_max, 'WARN');
    }
});

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.ON_BECOME_PUBLIC, 'study', 'hematologyResults', function(scriptErrors, helper, row, oldRow) {
    row.reviewedBy = LABKEY.Security.currentUser.id;
});
