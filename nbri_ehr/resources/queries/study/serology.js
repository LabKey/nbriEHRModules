/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

require("ehr/triggers").initScript(this);

EHR.Server.TriggerManager.registerHandlerForQuery(EHR.Server.TriggerManager.Events.BEFORE_UPSERT, 'study', 'serology', function(helper, scriptErrors, row, oldRow) {

    if (row.result) {
        // result must be NEGATIVE, POSITIVE, INDETERMINATE OR NA
        if (row.result !== 'NEGATIVE' && row.result !== 'POSITIVE' && row.result !== 'INDETERMINATE' && row.result !== 'NA') {
            EHR.Server.Utils.addError(scriptErrors, 'result', 'Result must be NEGATIVE, POSITIVE, INDETERMINATE OR NA', 'ERROR');
        }
        else if (row.result.toLowerCase() == 'POSITIVE'.toLowerCase()) {
            EHR.Server.Utils.addError(scriptErrors, 'result', 'Animal ' + row.Id + ': Value out of range - POSITIVE.', 'WARN');
        }
    }
});