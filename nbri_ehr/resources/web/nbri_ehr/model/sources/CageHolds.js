/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
EHR.model.DataModelManager.registerMetadata('CageHolds', {
    byQuery: {
        'nbri_ehr.cageHolds': {
            rowid: {
                allowBlank: true,
                nullable: true,
                hidden: true
            },
            // set by the server from the cages
            room: {
                allowBlank: true,
                nullable: true,
                hidden: true
            },
            primaryCage: {
                allowBlank: false,
                nullable: false,
                lookup: {
                    displayColumn: 'location',
                    filterArray: [LABKEY.Filter.create('dateDisabled', null, LABKEY.Filter.Types.ISBLANK)]
                }
            },
            holdCage: {
                allowBlank: false,
                nullable: false,
                lookup: {
                    displayColumn: 'location',
                    filterArray: [LABKEY.Filter.create('dateDisabled', null, LABKEY.Filter.Types.ISBLANK)]
                }
            },
            date: {
                allowBlank: false,
                nullable: false,
                getInitialValue: function (v) {
                    return v || new Date();
                }
            },
            enddate: {
                allowBlank: true,
                nullable: true
            },
            remark: {
                xtype: 'textarea',
                height: 75
            }
        }
    }
});
