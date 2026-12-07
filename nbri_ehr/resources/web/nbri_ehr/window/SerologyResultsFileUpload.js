/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
Ext4.define('NBRI_EHR.window.SerologyResultsFileUpload', {
    extend: 'Ext.window.Window',
    modal: true,
    closeAction: 'destroy',
    title: 'Upload VRL Data',
    defaults: {
        border: false
    },
    animalIdHeaders: ['Animal ID', 'Client ID', 'Id'],
    testsNotFound: [],
    testsWithData: [],
    clinpathFields: [
        {import: 'Animal ID', form:'Id'},
        {import: 'Client ID', form:'Id'},
        {import: 'Date Sample Collected', form: 'date'},
        {import: 'Id', form: 'Id'},
        {import: 'Method', form: 'method'}
    ],

    expectedOtherColumns: ['ID', 'Animal ID', 'Agent', 'Method', 'Result', 'Vendor'],

    initComponent: function(){

        var me = this;

        const fileForm = Ext4.create('Ext.form.Panel', {
            width: 500,
            bodyPadding: 10,
            renderTo: Ext4.getBody(),
            items: [{
                xtype: 'fieldset',
                layout: {
                    type: 'hbox',
                    pack: 'justify'
                },
                style: 'padding-left: 0px;',
                border: false,
                items: [{
                    xtype: 'ldk-linkbutton',
                    text: '[Serology Template]',
                    style: 'padding-right: 50px;',
                    scope: this,
                    linkTarget: '_blank',
                    handler: function () {
                        LABKEY.Utils.convertToExcel({
                            fileName : 'Serology_VRL_Template.xlsx',
                            sheets : [{
                                name: 'Results',
                                data: [['Animal ID','Date Sample Collected', 'Vendor', 'Method', 'Agent', 'Result']]
                            }]
                        });
                    }
                }]
            },{
                html : '\'This upload allows importing Serology lab results from file directly into the form. After upload, the form must be submitted in order to save the data to the animal records. See the file template for the correct file format. Column header labels are required for upload.',
                style: 'padding-bottom: 10px;',
                border: false
            },{
                xtype: 'filefield',
                name: 'serFile',
                id: 'serFile',
                fieldLabel: 'File',
                labelWidth: 50,
                msgTarget: 'side',
                allowBlank: false,
                anchor: '100%',
                buttonText: 'Select File...'
            }],

            buttons: [{
                text: 'Upload',
                id: "upload-run-field",
                name: "upload-run-field",
                handler: function() {
                    const form = this.up('form').getForm();
                    form.submit({
                        url: LABKEY.ActionURL.buildURL("assay", "assayFileUpload"),
                        params:  { 'X-LABKEY-CSRF': LABKEY.CSRF },
                        success: function(form, action) {
                            me.handleDataUpload(form, action);
                        },
                        failure: function(form, action) {
                            if (action.result?.message) {
                                Ext4.Msg.alert('Failed', action.result.message);
                            }
                            else {
                                Ext4.Msg.alert('Failed', 'The file failed to upload.');
                            }
                        }
                    });
                }
            }]
        });

        this.items = [fileForm];

        this.callParent(arguments);
    },

    handleContent: function(content) {
        if (!content) {
            Ext4.Msg.alert("Upload Failed", "The data file has no content");
            return;
        }
        if (!content.sheets || content.sheets.length == 0) {
            // expected the data file to be parsed as jsonTSV
            Ext4.Msg.alert("Upload Failed", "The data file has no sheets of data");
            return;
        }

        var sheet = content.sheets[0];
        var data = sheet.data;
        if (!data.length) {
            Ext4.Msg.alert("Upload Failed", "The data file contains no rows");
            return;
        }

        this.doParse(data);
    },

    handleDataUpload: function(f, action) {
        if (!action || !action.result)
        {
            Ext4.Msg.alert("Upload Failed", "Failed to upload the data file.");
            return;
        }
        if (!action.result.id) {
            Ext4.Msg.alert("Upload Failed", "Failed to upload the data file: " + action.result);
            return;
        }

        Ext4.Msg.wait("Uploading...");

        var data = new LABKEY.Exp.Data(action.result);

        if (!data.content) {
            data.getContent({
                format: 'jsonTsv',
                scope: this,
                successCallback: function (content, format) {
                    data.content = content;
                    this.handleContent(content);
                },
                failureCallback: function (error, format) {
                    Ext4.Msg.hide();
                    Ext4.Msg.alert("Upload Failed", "An error occurred while fetching the contents of the data file. Please verify the file format and extension: " + error.exception);
                }
            });
        }
        else {
            Ext4.Msg.hide();
        }
    },

    rowHasResults: function(row) {
        let hasResults = false;
        for (let i = 0; i < row.length; i++) {
            if (row[i] && (typeof row[i] === 'number' || row[i].trim() !== '')) {
                hasResults = true;
                break;
            }
        }
        return hasResults;
    },

    validRow: function(headerRow, row, index, errors) {
        const idIndex = headerRow.findIndex((item) => {
            return this.animalIdHeaders.includes(item)
        });
        if (idIndex === -1) {
            errors.push('Animal ID column not found in header. The expected animal ID column header in one of: ' + this.animalIdHeaders.join(', '));
            return false;
        }

        if (!this.rowHasResults(row)) {
            console.log('Skipping empty row ' + (index + 1));
            return false;
        }

        if (!row[idIndex]) {
            errors.push('Animal ID not found in row ' + (index + 1));
            return false;
        }

        return true;
    },

    handleData: function(parsed, headerRow, headerRowIdx, clinpathRuns, errors) {
        let serologyRecords = [];

        for (let i = headerRowIdx + 1; i < parsed.length; i++) {
            const row = parsed[i];
            if (!row || row.length < 1) {
                continue;
            }
            if (this.validRow(headerRow, row, i, errors)) {
                // First insert clinpath runs and get those runIds

                let animalIndex = headerRow.findIndex(i => this.animalIdHeaders.indexOf(i) !== -1);
                let animalId = row[animalIndex]?.toString().toUpperCase();
                if (!animalId) {
                    errors.push('Animal ID not found in row ' + rowIdx);
                    return;
                }

                if (!clinpathRuns[animalId]) {
                    clinpathRuns[animalId] = this.processOrganismClinpathRecord(headerRow, row, parsed);
                }

                // Fill in test results
                let serologyRow = this.processOrganismRow(headerRow, row, i, clinpathRuns[animalId].serologyRun.record[0].getData(false).objectid, errors);
                if (serologyRow?.length) {
                    clinpathRuns[animalId].serologyRun.hasData = true;
                }

                if (serologyRow && serologyRow.length) {
                    serologyRecords = serologyRecords.concat(serologyRow);
                }

                if (!serologyRow?.length) {
                    errors.push('Test not found in system. Please contact your admin to enter the test into the list of tests. Row: ' + i);
                }
            }
        }

        Object.keys(clinpathRuns).forEach((animalId) => {
            if (!clinpathRuns[animalId].serologyRun.hasData) {
                this.targetStore.remove(clinpathRuns[animalId].serologyRun.record);
                delete clinpathRuns.serologyRun;
            }
        });

        return {serologyRecords};
    },

    deleteClinpathRuns: function(clinpathRuns) {
        Object.keys(clinpathRuns).forEach((animalId) => {
            if (clinpathRuns[animalId].serologyRun) {
                this.targetStore.remove(clinpathRuns[animalId].serologyRun.record);
            }
        });
    },

    doParse: function(parsed){
        const errors = [];
        const warnings = [];

        let serologyRecords = [];

        Ext4.Msg.wait('Processing...');

        let headerRow;
        let headerRowIdx = 0;
        for (let i = 0; i < parsed.length; i++) {
            const row = parsed[i];
            if (!row || row.length < 1) {
                errors.push('Row ' + i + ': not enough items in row');
                continue;
            }

            // Iterate until header row is found
            if (!headerRow) {
                // Look for animal id column to identify header row
                if (row.some(col => this.animalIdHeaders.includes(col))) {
                    headerRow = row;
                    headerRowIdx = i;
                    this.testsNotFound = [...headerRow];

                    this.expectedOtherColumns.forEach((col) => {
                        if (this.testsNotFound.includes(col)) {
                            this.testsNotFound.splice(this.testsNotFound.indexOf(col), 1);
                        }
                    });

                    const dataRowCount = parsed.length - 1;
                    if (dataRowCount > 200) {
                        errors.push('Row Count - ' + dataRowCount + ': Import maximum is 200 rows.  Please split your import into multiple uploads and submit the form between each upload.');
                    }
                }
            }
            else {
                break;
            }
        }

        let clinpathRuns = {};
        if (!errors?.length) {

            let organismResults = this.handleData(parsed, headerRow, headerRowIdx, clinpathRuns, errors);
            serologyRecords = organismResults.serologyRecords;

            if (!headerRow) {
                errors.push('Header row for the data not found.  Please check your file and try again.');
            }

            this.testsNotFound.forEach((test) => {
                if (this.testsWithData.includes(test)) {
                    warnings.push('Missing Test: ' + test);
                }
            });

            Ext4.Msg.hide();
        }

        if (errors.length){
            Ext4.Msg.alert('Error', 'The following errors were found: <p>' + errors.map(e => {
                return '<br>' + LABKEY.Utils.encodeHtml(e);
            }));

            this.deleteClinpathRuns(clinpathRuns);

            return;
        }

        if (warnings.length){
            Ext4.Msg.show({
                title: 'Warning',
                msg: 'Data was found in the following columns with no corresponding registered tests. The upload will skip this data. Contact your administrator to add new tests. Continue with the upload?<p>' + warnings.map(e => {
                    return '<br>' + LABKEY.Utils.encodeHtml(e);
                }),
                buttons: Ext4.Msg.YESNO,
                icon: Ext4.Msg.QUESTION,
                autoScroll: true,
                maxHeight: 1000,
                scope: this,
                fn: function(btn){
                    if(btn === 'yes')
                    {
                        this.finishUpload(serologyRecords);
                    }
                    else {
                        this.deleteClinpathRuns(clinpathRuns);
                    }
                }
            }, this);
        }
        else {
            this.finishUpload(serologyRecords);
        }
    },

    finishUpload: function(serologyRecords) {
        if (serologyRecords?.length){
            this.serologyStore.add(serologyRecords);
            this.selectTestTab('Serology');
        }
        this.close();
    },

    processOrganismRow: function(headerRow, row, rowIdx, runId, errors) {
        const records = [];

        const animalIndex = headerRow.findIndex(i => this.animalIdHeaders.indexOf(i) !== -1);
        const dateIndex = headerRow.indexOf('Date');
        const resultIndex = headerRow.indexOf('Result');
        const agentIndex = headerRow.indexOf('Agent');
        const methodIndex = headerRow.indexOf('Method');
        const vendorIndex = headerRow.indexOf('Vendor');

        const animalId = row[animalIndex]?.toString().toUpperCase();
        const testResult = row[resultIndex];

        if (!animalId) {
            errors.push('Animal ID not found in row ' + rowIdx);
            return;
        }

        if (!testResult) {
            errors.push('Test result not found in row ' + rowIdx);
            return;
        }

        const result = {
            Id: animalId,
            runid: runId
        };

        if (testResult) {
            result.result = testResult.toUpperCase();
        }
        if (row[agentIndex]) {
            result.virus = row[agentIndex];
        }
        if (row[methodIndex]) {
            result.method = row[methodIndex];
        }
        if (row[vendorIndex]) {
            result.vendor = row[vendorIndex];
        }
        if (row[dateIndex]) {
            result.date = row[dateIndex];
        }

        result.tissue = 'SERUM';

        records.push(result);
        return records;
    },

    processOrganismClinpathRecord: function(headerRow, row, allRows){
        let serologyRecord = { servicerequested: 'VRL' };

        this.clinpathFields.forEach(function(field){
            const importIndex = headerRow.indexOf(field.import);
            if (importIndex > -1) {
                let value = row[importIndex];
                if (value) {
                    if (field.form === 'Id') {
                        value = value?.toString().toUpperCase();
                    }
                    serologyRecord[field.form] = value;
                }
            }
        });

        serologyRecord.tissue = 'SERUM';

        serologyRecord = this.targetStore.add(serologyRecord);

        return {serologyRun: {record: serologyRecord, hasData: false}};
    },

    selectTestTab: function(panel) {
        const tabpanel = this.targetGrid.up('ehr-dataentrypanel')?.down("tabpanel");

        if (tabpanel) {
            tabpanel.items.each((tab) => {
                if (tab.title === panel) {
                    tabpanel.setActiveTab(tab);
                }
            });
        }
    }
});

EHR.DataEntryUtils.registerGridButton('SEROLOGY_RESULTS_FILE_UPLOAD', function(config){
    return Ext4.Object.merge({
        text: 'Upload VRL Data',
        tooltip: 'Click to bulk import VRL records from an Excel or TSV file.',
        handler: function(btn){
            const grid = btn.up('grid');
            LDK.Assert.assertNotEmpty('Unable to find grid in LABRESULTS_FILE_UPLOAD button', grid);

            const grids = grid.getBubbleParent()?.query('grid');
            if (!grids) {
                Ext4.Msg.alert('Error', 'The form did not load correctly. Try reloading the page or contacting your administrator if the problem persists.');
            }

            const serologyStore = grids.find(item => item.title === 'Serology')?.getStore();

            if (!serologyStore) {
                Ext4.Msg.alert('Error', 'There was an error getting the serology store.  Please contact your administrator.');
            }

            Ext4.create('NBRI_EHR.window.SerologyResultsFileUpload', {
                targetGrid: grid,
                targetStore: grid.store,
                serologyStore: serologyStore,
            }).show();
        }
    });
});