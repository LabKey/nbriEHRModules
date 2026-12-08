/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

EHR.model.DataModelManager.registerMetadata('LabworkChild', {
    allQueries: {
        Id: {
            editable: false
        },
        testid: {
            editorConfig: {
                plugins: [{
                    ptype: 'ldk-usereditablecombo',
                    allowChooseOther: false
                }]
            }
        },
        result: {
            allowBlank: true,
            columnConfig: {
                renderer: function (value, metaData, record, rowIndex, colIndex, store) {
                    var errs;

                    if (!record.isValid()){
                        errs = record.validate().getByField(metaData.column.name);
                        if (errs.length) {
                            const errors = errs.find(e => e.severity == 'ERROR')
                            if (!errors) {
                                const validateMsg = errs[0]?.msg;
                                if (validateMsg) {
                                    if (validateMsg.indexOf('Range not found') > -1) {
                                        metaData.tdCls = metaData.tdCls.concat(' lab-test-ref-unknown')
                                    }
                                    else if (validateMsg.indexOf('Value LOW out of range') > -1) {
                                        metaData.tdCls = metaData.tdCls.concat(' lab-test-ref-low')
                                    }
                                    else if (validateMsg.indexOf('Value HIGH out of range') > -1 || validateMsg.indexOf('Value out of range - POSITIVE') > -1) {
                                        metaData.tdCls = metaData.tdCls.concat(' lab-test-ref-high')
                                    }
                                    else {
                                        metaData.tdCls = metaData.tdCls.concat(' labkey-grid-cell-invalid')
                                    }
                                }
                            }
                            else {
                                metaData.tdCls = metaData.tdCls.concat(' labkey-grid-cell-invalid')
                            }
                        }
                    }

                    if (!metaData.hasOwnProperty('showTooltip') || metaData.showTooltip === true) {
                        LABKEY.ext4.Util.buildQtip({
                            displayValue: value,
                            value: value,
                            meta: metaData.column,
                            record: record,
                            store: store,
                            cellMetaData: metaData
                        });
                    }

                    return value; // Return the cell value
                }
            }
        }
    }
});
