/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */

var clinpathStore;
var dataEntryPanel;

function populateTestRows(rows, runId, animalId, date, tissue) {
    Ext4.Array.forEach(rows, function (row) {
        let data = {
            Id: animalId,
            date: date,
            runid: runId
        };

        data.tissue = row['tissue']?.value || tissue;
        data.method = row['method']?.value;

        if (row['testname']) {
            data[row['testfieldname']?.value || 'testid'] = row['testname'].value;
        }

        this.testStore.add(data);
    }, this);
}

function selectTestTab(panel) {
    const tabpanel = dataEntryPanel.down("tabpanel");
    tabpanel.items.each((tab) => {
        if(tab.title === panel) {
            tabpanel.setActiveTab(tab);
            console.log("select tab: " + panel)
        }

    }, this);
}

function onLoadTests(results, runId, panel, animalId, date, tissue, dataset){
    let rows = [{}];  // empty row for panels with no tests

    // if panel has tests then populate rows
    if (results && results.rows && results.rows.length) {
        rows = results.rows;
    }

    this.testStore = dataEntryPanel.storeCollection.getClientStoreByName(dataset);

    let exists = false;
    this.testStore.each(function(r){
        if (r.get('runid') === runId){
            exists = true;
        }
    }, this);

    if (exists) {
        Ext4.Msg.confirm('Confirm', 'The results for this work-up have already been added below. Do you want to another set of results for this work-up?', function(val){
            if (val == 'yes')
                populateTestRows(rows, runId, animalId, date, tissue);
        }, this);
    }
    else {
        populateTestRows(rows, runId, animalId, date, tissue);
    }
}

function loadtests(runId){
    if (!clinpathStore) {
        console.error('No clinpath store');
        return;
    }

    const record = clinpathStore.data.findBy(function (rec) {
        return rec.get('objectid') === runId
    });

    if (!record) {
        console.error('No record found for runId ' + runId);
        return;
    }

    const animalId = record.get('id');
    const date = record.get('date');
    const panel = record.get('servicerequested');

    const tissue = record.get('tissue');
    const type = record.get('type');
    const dataset = record.get('type/category');

    if (!type || !dataset) {
        console.error('Target dataset not found. Incomplete lab test data.');
        return;
    }

    if (type)
        selectTestTab(type);

    if (!animalId || !date || !panel || panel === "null") {
        Ext4.Msg.alert("Missing Required Fields", "Id, date and panel are required fields to populate results.");
        console.error("Missing required fields to populate test data.");
        return;
    }

    LABKEY.Query.selectRows({
        schemaName: 'ehr_lookups',
        queryName: 'labwork_panels',
        requiredVersion: 9.1,
        columns: 'servicename,testname,testfieldname,servicename/dataset/category',
        filterArray: [LABKEY.Filter.create('servicename/servicename', panel, LABKEY.Filter.Types.EQUAL)],
        failure: LDK.Utils.getErrorCallback(),
        success: function(results) {
            onLoadTests(results, runId, panel, animalId, date, tissue, dataset)
        },
        error: function(error) {
            Ext4.Msg.alert("There was an error loading the tests: " + error);
            console.error("There was an error loading the tests: ", error);
        },
        scope: this
    });
}



EHR.model.DataModelManager.registerMetadata('ClinPathRuns', {
    byQuery: {
        'study.clinpathRuns': {

            objectid: {
                label: "Tests",
                helpPopup: 'Please enter the required fields.',
                columnConfig: {
                    label: "Tests",
                    width: 130,
                    helpPopup: 'Please enter the required fields.',
                    renderer: function(value, metaData, record, recordIndex, columnIndex, dataSource, me) {
                        if (!clinpathStore)
                            clinpathStore = record.store;

                        if (!dataEntryPanel)
                            dataEntryPanel = me.up('ehr-dataentrypanel');

                        const btnId = "addResultsBtn-" + value;
                        Ext4.defer(function()
                        {
                            // Attach the onclick handler in a deferred function so that it fires after the renderer function is executed.
                            LABKEY.Utils.attachEventHandler(btnId, "click", function () {
                                return loadtests(value);
                            });
                        }, 100);
                        return `<button type="button" id="${btnId}" class="labkey-button">Add Results</button>`;
                    },
                    scope: this,
                }
            },
            servicerequested: {
                allowBlank: false,
                xtype: 'nbri_ehr-labpanelcombo',
                columnConfig: {
                    width: 260
                },
                editorConfig: {
                    caseSensitive: false,
                    anyMatch: true,
                    listConfig: {
                        innerTpl: '{[(values.dataset ? "<b>" + LABKEY.Utils.encodeHtml(values.dataset) + ":</b> " : "") + LABKEY.Utils.encodeHtml(values.servicename)]}',
                        getInnerTpl: function(){
                            return this.innerTpl;
                        }
                    }
                }
            },
            tissue: {
                xtype: 'combo',
                lookup: {
                    schemaName: 'ehr_lookups',
                    queryName: 'clinpath_tissue',
                    displayColumn: 'value',
                    keyColumn: 'value',
                },
                editorConfig: {
                    xtype: 'combo',
                },
                columnConfig: {
                    width: 300
                },
            },
            vet: {
                hidden: false,
                // allowBlank: false,
                columnConfig: {
                    width: 200
                },
            },
            performedby: {
                defaultValue: LABKEY.Security.currentUser.displayName ,
                hidden: false
            },
            'type/category': {
                hidden: true
            }
        }
    }
});