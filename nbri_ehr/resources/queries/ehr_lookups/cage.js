/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
var LABKEY = require("labkey");

var triggerHelper = new org.labkey.nbri_ehr.query.NBRI_EHRTriggerHelper(LABKEY.Security.currentUser.id, LABKEY.Security.currentContainer.id);

// Width of ehr_lookups.cage.location. The derived key builds on the room key, which is itself derived, so it can
// overrun the column; reject it here rather than letting the database raise an unreadable error.
var MAX_LOCATION_LENGTH = 100;

// 'location' is not user editable, so it is absent from the incoming row map and the value this script
// derives has nowhere to land. Declaring it managed reserves a slot so the derived key is persisted.
function managedColumns() {
    return {
        insert: ["location"],
        update: ["location"],
    };
}

function onUpsert(row, oldRow, errors){
    if (extraContext.dataSource != "etl") {
        if (!row.location) {
            if (oldRow && oldRow.location) {
                row.location = oldRow.location;
                return;
            }

            if (!row.room) {
                errors['room'] = 'Room is required.';
                return;
            }

            let location = row.room;
            if (row.cage)
                location += '-' + row.cage;

            if (location.length > MAX_LOCATION_LENGTH) {
                errors['cage'] = 'Room and cage are too long: they combine to a ' + location.length + ' character location key, which cannot exceed ' + MAX_LOCATION_LENGTH + '.';
                return;
            }

            row.location = location;
        }
    }
}

function beforeInsert(row, errors){
    onUpsert(row, undefined, errors);
}

function beforeUpdate(row, oldRow, errors){
    onUpsert(row, oldRow, errors);

    if (extraContext.dataSource !== "etl" && row.dateDisabled && !triggerHelper.isSameDay(row.dateDisabled, oldRow.dateDisabled || null)) {
        let held = triggerHelper.cageHoldsActiveOnDisable(null, row.location || oldRow.location, row.dateDisabled);
        if (held) {
            errors['dateDisabled'] = held;
        }
    }
}

function beforeDelete(row, errors) {
    if (extraContext.dataSource != "etl") {
        if (!row.location) {
            errors[null] = 'Location is required.';
        }
        else {
            let currentlyHoused = triggerHelper.totalHousingRecords(row.location);
            if (currentlyHoused > 0) {
                errors[null] = 'Cannot delete. There are ' + currentlyHoused + ' animals currently housed in this cage.';
            }
            else {
                let held = triggerHelper.cageHoldsActiveOnDelete(row.location);
                if (held) {
                    errors[null] = held;
                }
            }
        }
    }
}