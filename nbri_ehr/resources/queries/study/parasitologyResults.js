/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

require("ehr/triggers").initScript(this);

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.BEFORE_UPSERT, 'study', 'parasitologyResults', function(helper, scriptErrors, row, oldRow) {
    if (row.result && row.result.toLowerCase() == 'POSITIVE'.toLowerCase()) {
        EHR.Server.Utils.addError(scriptErrors, 'result', 'Animal ' + row.Id + ': Value out of range - POSITIVE.', 'WARN');
    }
});