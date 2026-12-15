/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

require("ehr/triggers").initScript(this);

var triggerHelper = new org.labkey.nbri_ehr.query.NBRI_EHRTriggerHelper(LABKEY.Security.currentUser.id, LABKEY.Security.currentContainer.id);

// Rhino hands Java an undefined argument as an object ConvertHelper can't read
function orNull(value) {
    return value === undefined ? null : value;
}

function onInit(event, helper) {
    // active holds are loaded with the date they actually started
    helper.setScriptOptions({
        allowDatesInDistantPast: true,
        requiresStatusRecalc: false
    });
}

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.BEFORE_UPSERT, 'nbri_ehr', 'cageHolds', function (helper, scriptErrors, row, oldRow) {
    if (!row.primaryCage || !row.holdCage) {
        return;
    }

    var room = triggerHelper.cageHoldRoom(row.primaryCage, row.holdCage);
    row.room = room ? String(room) : null;

    var problems = triggerHelper.validateCageHold(orNull(row.rowid), row.primaryCage, row.holdCage, orNull(row.date), orNull(row.enddate));
    for (var field in problems) {
        EHR.Server.Utils.addError(scriptErrors, field, String(problems[field]), 'ERROR');
    }

    var ending = !!row.enddate && (!oldRow || !triggerHelper.isSameDay(orNull(row.enddate), orNull(oldRow.enddate)));
    if (ending) {
        var tooSmall = triggerHelper.cageHoldEndWarnings(row.primaryCage, row.holdCage, orNull(row.enddate));
        for (var i = 0; i < tooSmall.size(); i++) {
            EHR.Server.Utils.addError(scriptErrors, 'enddate', String(tooSmall.get(i)), 'WARN');
        }
    }
});
