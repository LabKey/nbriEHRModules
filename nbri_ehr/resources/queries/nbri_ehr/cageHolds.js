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

// A partial update carries only the fields it changes
function saved(row, oldRow, field) {
    return orNull(oldRow && !(field in row) ? oldRow[field] : row[field]);
}

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.BEFORE_UPSERT, 'nbri_ehr', 'cageHolds', function (helper, scriptErrors, row, oldRow) {
    var primaryCage = saved(row, oldRow, 'primaryCage');
    var holdCage = saved(row, oldRow, 'holdCage');
    if (!primaryCage || !holdCage) {
        return;
    }

    var room = triggerHelper.cageHoldRoom(primaryCage, holdCage);
    row.room = room ? String(room) : null;

    var enddate = saved(row, oldRow, 'enddate');
    var problems = triggerHelper.validateCageHold(saved(row, oldRow, 'rowid'), primaryCage, holdCage, saved(row, oldRow, 'date'), enddate);
    for (var field in problems) {
        EHR.Server.Utils.addError(scriptErrors, field, String(problems[field]), 'ERROR');
    }

    var ending = !!enddate && (!oldRow || !triggerHelper.isSameDay(enddate, orNull(oldRow.enddate)));
    if (ending) {
        var tooSmall = triggerHelper.cageHoldEndWarnings(primaryCage, holdCage, enddate);
        for (var i = 0; i < tooSmall.size(); i++) {
            EHR.Server.Utils.addError(scriptErrors, 'enddate', String(tooSmall.get(i)), 'WARN');
        }
    }
});
