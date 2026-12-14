/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
require("ehr/triggers").initScript(this);

var triggerHelper = new org.labkey.nbri_ehr.query.NBRI_EHRTriggerHelper(LABKEY.Security.currentUser.id, LABKEY.Security.currentContainer.id);
var departures = [];

function onInit(event, helper){
    helper.setScriptOptions({
        requiresStatusRecalc: false
    });

}

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.AFTER_INSERT, 'study', 'departure', function(helper, scriptErrors, row, oldRow) {

    if (row.id) {
        departures.push(row.id);
    }
});

// Only a public departure closed the animal's records (shared ON_BECOME_PUBLIC handler), so only its delete reopens them.
// After a re-arrival those records were superseded, so reopening them would leave two current housings.
EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.AFTER_DELETE, 'study', 'departure', function(helper, scriptErrors, row) {
    if (!row.Id || !row.date || !row.QCStateLabel || !EHR.Server.Security.getQCStateByLabel(row.QCStateLabel).PublicData)
        return;

    if (triggerHelper.hasArrivalAfter(row.Id, row.date)) {
        console.log('not reopening records for ' + row.Id + ': the animal re-arrived after the deleted departure');
        return;
    }

    var reopened = triggerHelper.reopenRecordsClosedOnDate(helper.getScriptOptions().datasetsToClose, row.Id, row.date);
    if (reopened) {
        reopened.split(';').forEach(function(queryName) {
            helper.addTableModified('study', queryName);
        });
    }
});

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.COMPLETE, 'study', 'departure', function(event, errors, helper){

    if (!helper.isETL() && helper.isEHRDataEntry()) {
        triggerHelper.updateProcedureOrdersToCompleted(departures);
    }
});
