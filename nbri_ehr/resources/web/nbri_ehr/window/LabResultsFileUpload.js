/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */



Ext4.define('NBRI_EHR.window.LabResultsFileUpload', {
    extend: 'Ext.window.Window',
    modal: true,
    closeAction: 'destroy',
    title: 'Upload IDEXX Data',
    defaults: {
        border: false
    },
    animalIdHeaders: ['Animal ID', 'Client ID'],
    testsNotFound: [],
    testsWithData: [],

    clinpathFields: [
        {import: 'Animal ID', form:'Id'},
        {import: 'Client ID', form:'Id'},
        {import: 'Date Sample Collected', form: 'date'},
        {import: 'Specimen', form: 'tissue'},
        {import: 'Type', form: 'method'}
    ],

    clinpathTissuesMap: {
        'Anticoagulated Whole Blood; Serum': 'Blood',
    },

    organismResultsMap: {
        '-': 'Negative',
        '+': 'Positive'
    },

    expectedOtherColumns: ['Case Number', 'ID', 'Animal ID', 'Age', 'Strain', 'Client ID', 'Group ID', 'Date Sample Collected', 'Specimen', 'Type', 'Species', 'Unclassified (/uL)'],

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
                    text: '[Microbiology/Parasitology Template]',
                    style: 'padding-right: 50px;',
                    scope: this,
                    linkTarget: '_blank',
                    handler: function () {
                        LABKEY.Utils.convertToExcel({
                            fileName : 'Microbiology_Parasitology_Template.xlsx',
                            sheets : [{
                                name: 'Results',
                                data: [['Client ID','Test','Result']]
                            }]
                        });
                    }
                }, {
                    xtype: 'ldk-linkbutton',
                    text: '[Blood Chem/CBC Template]',
                    scope: this,
                    linkTarget: '_blank',
                    handler: function () {
                        const headers = ['Animal ID', 'Date Sample Collected'];
                        this.hematologyTestsStore.each((item) => {
                            headers.push(!item.data.aliases ? item.data.testid : item.data.aliases);
                        });
                        this.chemistryTestsStore.each((item) => {
                            headers.push(!item.data.aliases ? item.data.testid : item.data.aliases);
                        });
                        LABKEY.Utils.convertToExcel({
                            fileName: 'BloodChem_CBC_Template.xlsx',
                            sheets: [{
                                name: 'Results',
                                data: [
                                    headers
                                ]
                            }]
                        });
                    }
                }]
            },{
                html : 'This upload allows importing IDEXX CBC/Blood Chemistry or IDEXX Microbiology/Parasitology lab results from file directly into the form. After upload, the form must be submitted in order to save the data to the animal records. The expected file format is different depending on the lab result type. See the templates for the expected columns.',
                style: 'padding-bottom: 10px;',
                border: false
            },{
                xtype: 'filefield',
                name: 'idexxFile',
                id: 'idexxFile',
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

        let storeId = ['ehr_lookups', 'hematology_tests', 'testid', 'testid'].join('||');
        this.hematologyTestsStore = Ext4.StoreMgr.get(storeId);

        storeId = ['ehr_lookups', 'chemistry_tests', 'testid', 'testid'].join('||');
        this.chemistryTestsStore = Ext4.StoreMgr.get(storeId);

        storeId = ['ehr_lookups', 'microbiology_tests', 'testid', 'testid'].join('||');
        this.microbiologyTestsStore = Ext4.StoreMgr.get(storeId);

        storeId = ['ehr_lookups', 'parasitology_tests', 'testid', 'testid'].join('||');
        this.parasitologyTestsStore = Ext4.StoreMgr.get(storeId);

        storeId = ['ehr_lookups', 'misc_tests', 'testid', 'testid'].join('||');
        this.miscTestsStore = Ext4.StoreMgr.get(storeId);

        this.callParent(arguments);
    },

    handleContent: function(content)
    {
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
                    Ext4.Msg.alert("Upload Failed", "An error occurred while fetching the contents of the data file: " + error.exception);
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

    isPivotFormat: function(header) {
        return !header.includes('Test');
    },

    handlePivotData: function(parsed, headerRow, headerRowIdx, clinpathRuns, errors) {
        let hematologyRecords = [];
        let chemistryRecords = [];
        let miscRecords = [];

        for (let i = headerRowIdx + 1; i < parsed.length; i++) {
            const row = parsed[i];
            if (!row || row.length < 1) {
                continue;
            }
            if (this.validRow(headerRow, row, i, errors)) {
                // First insert clinpath runs and get those runIds
                let localRun;

                // pivot format is for blood tests
                localRun = this.processBloodClinpathRecord(headerRow, row);

                // Fill in test results
                let hemRow = this.processBloodRow(headerRow, row, i, localRun.hemRun[0].getData(false).objectid, this.hematologyTestsStore);
                let chemRow = this.processBloodRow(headerRow, row, i, localRun.chemRun[0].getData(false).objectid, this.chemistryTestsStore);
                let miscRow = this.processBloodRow(headerRow, row, i, localRun.miscRun[0].getData(false).objectid, this.miscTestsStore);

                if (!hemRow?.length) {
                    this.targetStore.remove(localRun.hemRun);
                    delete localRun.hemRun;
                }
                else {
                    hematologyRecords = hematologyRecords.concat(hemRow);
                }

                if (!chemRow?.length) {
                    this.targetStore.remove(localRun.chemRun);
                    delete localRun.chemRun;
                }
                else {
                    chemistryRecords = chemistryRecords.concat(chemRow);
                }

                if (!miscRow?.length) {
                    this.targetStore.remove(localRun.miscRun);
                    delete localRun.miscRun;
                }
                else {
                    miscRecords = miscRecords.concat(miscRow);
                }

                if (localRun.hemRun && localRun.hemRun[0] && localRun.hemRun[0].get('Id')) {
                    clinpathRuns[localRun.hemRun[0].get('Id')] = localRun;
                }
                if (localRun.chemRun && localRun.chemRun[0] && localRun.chemRun[0].get('Id')) {
                    clinpathRuns[localRun.chemRun[0].get('Id')] = localRun;
                }
                if (localRun.miscRun && localRun.miscRun[0] && localRun.miscRun[0].get('Id')) {
                    clinpathRuns[localRun.miscRun[0].get('Id')] = localRun;
                }
            }
        }
        return {hematologyRecords, chemistryRecords, miscRecords};
    },

    handleData: function(parsed, headerRow, headerRowIdx, clinpathRuns, errors) {
        let microRecords = [];
        let parasitRecords = [];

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
                let microRow = this.processOrganismRow(headerRow, row, i, clinpathRuns[animalId].microRun.record[0].getData(false).objectid, this.microbiologyTestsStore, errors, true);
                if (microRow?.length) {
                    clinpathRuns[animalId].microRun.hasData = true;
                }

                let parasitRow = this.processOrganismRow(headerRow, row, i, clinpathRuns[animalId].parasitRun.record[0].getData(false).objectid, this.parasitologyTestsStore, errors, false);
                if (parasitRow?.length) {
                    clinpathRuns[animalId].parasitRun.hasData = true;
                }

                if (microRow && microRow.length) {
                    microRecords = microRecords.concat(microRow);
                }

                if (parasitRow && parasitRow.length) {
                    parasitRecords = parasitRecords.concat(parasitRow);
                }

                if (!parasitRow?.length && !microRow?.length) {
                    errors.push('Test not found in system. Please contact your admin to enter the test into the list of tests. Row: ' + i);
                }
            }
        }

        Object.keys(clinpathRuns).forEach((animalId) => {
            if (!clinpathRuns[animalId].microRun.hasData) {
                this.targetStore.remove(clinpathRuns[animalId].microRun.record);
                delete clinpathRuns.microRun;
            }
            if (!clinpathRuns[animalId].parasitRun.hasData) {
                this.targetStore.remove(clinpathRuns[animalId].parasitRun.record);
                delete clinpathRuns.parasitRun;
            }
        });

        return {microRecords, parasitRecords};
    },

    doParse: function(parsed){
        const errors = [];
        const warnings = [];
        let hematologyRecords = [];
        let chemistryRecords = [];
        let miscRecords = [];
        let microRecords = [];
        let parasitRecords = [];
        let pivotFormat = false;

        Ext4.Msg.wait('Processing...');

        let headerRow;
        let headerRowIdx = 0;
        for (let i = 0; i < parsed.length; i++) {
            const row = parsed[i];
            if (!row || row.length < 1) {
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

                    if (this.isPivotFormat(headerRow)) {
                        pivotFormat = true;
                    }

                    const dataRowCount = parsed.length - 1;
                    if (pivotFormat && dataRowCount > 50) {
                        errors.push('Row Count - ' + dataRowCount + ': Import maximum is 50 rows.  Please split your import into multiple uploads and submit the form between each upload.');
                    }
                    else if(!pivotFormat && dataRowCount > 200) {
                        errors.push('Row Count - ' + dataRowCount + ': Import maximum is 200 rows.  Please split your import into multiple uploads and submit the form between each upload.');
                    }
                }
            }
            else {
                break;
            }
        }

        if (!headerRow) {
            errors.push('Header row for the data not found. Please check your file and ensure it has an "Animal ID" or "Client ID" column.');
        }

        let clinpathRuns = {};
        if (!errors?.length) {

            if (pivotFormat) {
                let bloodResults = this.handlePivotData(parsed, headerRow, headerRowIdx, clinpathRuns, errors);
                hematologyRecords = bloodResults.hematologyRecords;
                chemistryRecords = bloodResults.chemistryRecords;
                miscRecords = bloodResults.miscRecords;
            }
            else {
                let organismResults = this.handleData(parsed, headerRow, headerRowIdx, clinpathRuns, errors);
                microRecords = organismResults.microRecords;
                parasitRecords = organismResults.parasitRecords;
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
                    if(btn === 'yes') {
                        this.finishUpload(chemistryRecords, hematologyRecords, miscRecords, parasitRecords, microRecords);
                    }
                    else {
                        this.deleteClinpathRuns(clinpathRuns);
                    }
                }
            }, this);
        }
        else {
            this.finishUpload(chemistryRecords, hematologyRecords, miscRecords, parasitRecords, microRecords);
        }
    },

    finishUpload: function(chemistryRecords, hematologyRecords, miscRecords, parasitRecords, microRecords) {
        if (chemistryRecords?.length){
            this.chemistryStore.add(chemistryRecords);
            this.selectTestTab('Biochemistry');
        }

        if (hematologyRecords?.length){
            this.hematologyStore.add(hematologyRecords);
            this.selectTestTab('Hematology');
        }

        if (miscRecords?.length){
            this.miscStore.add(miscRecords);
            this.selectTestTab('Misc Tests');
        }

        if (parasitRecords?.length){
            this.parasitologyStore.add(parasitRecords);
            this.selectTestTab('Parasitology');
        }

        if (microRecords?.length){
            this.microbiologyStore.add(microRecords);
            this.selectTestTab('Microbiology');
        }

        this.close();
    },

    deleteClinpathRuns: function(clinpathRuns) {
        Object.keys(clinpathRuns).forEach((animalId) => {
            if (clinpathRuns[animalId].microRun) {
                this.targetStore.remove(clinpathRuns[animalId].microRun.record);
            }
            if (clinpathRuns[animalId].parasitRun) {
                this.targetStore.remove(clinpathRuns[animalId].parasitRun.record);
            }
            if (clinpathRuns[animalId].hemRun) {
                this.targetStore.remove(clinpathRuns[animalId].hemRun);
            }
            if (clinpathRuns[animalId].chemRun) {
                this.targetStore.remove(clinpathRuns[animalId].chemRun);
            }
        });
    },

    // Match LabworkTypeTable.normalizeAliasString
    normalizeAlias: function(aliases) {
        if (aliases != null) {
            //remove whitespace and punctutation
            aliases = aliases.replace(/\s/g, "");
            aliases = aliases.replace(/;/g, ",");
            aliases = aliases.replace(/,+/g, ",");
        }

        return aliases;
    },
    
    processBloodRow: function(headerRow, row, rowIdx, runId, testStore, errors) {
        const records = [];
        let animalId;

        for (let i = 0; i < row.length; i++) {
            if (row[i]) {
                if (this.animalIdHeaders.includes(headerRow[i])) {
                    animalId = row[i]?.toString().toUpperCase();
                }

                let index = testStore.findBy((item) => {
                    return this.normalizeAlias(item.data.aliases) === this.normalizeAlias(headerRow[i]) || item.data.testid === headerRow[i];
                })

                if (!this.testsWithData.includes(headerRow[i])) {
                    this.testsWithData.push(headerRow[i]);
                }

                if (index !== -1) {
                    if (this.testsNotFound.includes(headerRow[i])) {
                        this.testsNotFound.splice(this.testsNotFound.indexOf(headerRow[i]), 1);
                    }
                    if (!animalId) {
                        errors.push('Animal ID not found in row ' + rowIdx);
                        return;
                    }

                    let test = {
                        Id: animalId,
                        testid: testStore.getAt(index).data.testid,
                        runid: runId
                    };

                    if (!isNaN(row[i])) {
                        if (testStore.getAt(index).data.importUnitMultiplier) {
                            test.result = (testStore.getAt(index).data.importUnitMultiplier * Number(row[i])).toFixed(3);
                        }
                        else {
                            test.result = Number(row[i]);
                        }
                    }
                    else {
                        test.qualresult = row[i];
                    }

                    records.push(test);
                }
            }
        }

        return records;
    },

    processOrganismRow: function(headerRow, row, rowIdx, runId, testStore, errors, init) {
        const records = [];

        const animalIndex = headerRow.findIndex(i => this.animalIdHeaders.indexOf(i) !== -1);
        const testIndex = headerRow.indexOf('Test');
        const resultIndex = headerRow.indexOf('Result');

        const animalId = row[animalIndex]?.toString().toUpperCase();
        const test = row[testIndex];
        const testResult = row[resultIndex];

        if (!animalId) {
            errors.push('Animal ID not found in row ' + rowIdx);
            return;
        }

        if (!test) {
            errors.push('Test not found in row ' + rowIdx);
            return;
        }

        if (init) {
            this.testsNotFound.push(test);
        }

        if (!testResult) {
            errors.push('Test result not found in row ' + rowIdx);
            return;
        }

        let index = testStore.findBy((item) => {
            return this.normalizeAlias(item.data.aliases) === this.normalizeAlias(test) || item.data.testid === test;
        })

        if (index === -1) {
            // microbiology and parasitology tests can be mixed so this is expected
            return;
        }

        this.testsNotFound.splice(this.testsNotFound.indexOf(test), 1);

        const result = {
            Id: animalId,
            organism: testStore.getAt(index).data.testid,
            runid: runId
        };

        const resultValue = this.organismResultsMap[testResult];
        if (resultValue) {
            result.result = resultValue;
        }
        else {
            result.otherResult = testResult;
        }

        records.push(result);
        return records;
    },

    getFluidPanel: function(headerRow, row) {
        return { servicerequested: 'IDEXX Fluid Analysis' };
    },

    processBloodClinpathRecord: function(headerRow, row){
        let hemRecord = { servicerequested: 'IDEXX CBC' };
        let chemRecord = { servicerequested: 'IDEXX Chemistry Panel' };
        let miscRecord = this.getFluidPanel(headerRow, row);

        this.clinpathFields.forEach(function(field){
            const importIndex = headerRow.indexOf(field.import);
            if (importIndex > -1) {
                let value = row[importIndex];
                if (value) {
                    if (field.form === 'Id') {
                        value = value.toString().toUpperCase();
                    }
                    hemRecord[field.form] = value;
                    chemRecord[field.form] = value;
                    miscRecord[field.form] = value;
                }
            }
        });

        hemRecord = this.targetStore.add(hemRecord);
        chemRecord = this.targetStore.add(chemRecord);
        miscRecord = this.targetStore.add(miscRecord);

        return {hemRun: hemRecord, chemRun: chemRecord, miscRun: miscRecord};
    },

    processOrganismClinpathRecord: function(headerRow, row, allRows){
        let microRecord = { servicerequested: 'IDEXX Microbiology Panel' };
        let parasitRecord = { servicerequested: 'IDEXX Parasitology Panel' };

        this.clinpathFields.forEach(function(field){
            const importIndex = headerRow.indexOf(field.import);
            if (importIndex > -1) {
                let value = row[importIndex];
                if (value) {
                    if (field.form === 'Id') {
                        value = value.toString().toUpperCase();
                    }
                    microRecord[field.form] = value;
                    parasitRecord[field.form] = value;
                }
            }
        });

        microRecord = this.targetStore.add(microRecord);
        parasitRecord = this.targetStore.add(parasitRecord);

        return {microRun: {record: microRecord, hasData: false}, parasitRun: {record: parasitRecord, hasData: false}};
    },

    selectTestTab: function(panel) {
        const tabpanel = this.targetGrid.up('ehr-dataentrypanel')?.down("tabpanel");

        if (tabpanel) {
            tabpanel.items.each((tab) => {
                if (tab.title === panel) {
                    tabpanel.setActiveTab(tab);
                    console.log("select tab: " + panel)
                }

            });
        }
    }
});

EHR.DataEntryUtils.registerGridButton('LABRESULTS_FILE_UPLOAD', function(config){
    return Ext4.Object.merge({
        text: 'Upload IDEXX Data',
        tooltip: 'Click to bulk import IDEXX records from an Excel or TSV file.',
        handler: function(btn){
            const grid = btn.up('grid');
            LDK.Assert.assertNotEmpty('Unable to find grid in LABRESULTS_FILE_UPLOAD button', grid);

            const grids = grid.getBubbleParent()?.query('grid');
            if (!grids) {
                Ext4.Msg.alert('Error', 'The form did not load correctly. Try reloading the page or contacting your administrator if the problem persists.');
            }

            const chemistryStore = grids.find(item => item.title === 'Biochemistry')?.getStore();
            const hematologyStore = grids.find(item => item.title === 'Hematology')?.getStore();
            const miscStore = grids.find(item => item.title === 'Misc Tests')?.getStore();
            const microbiologyStore = grids.find(item => item.title === 'Microbiology')?.getStore();
            const parasitologyStore = grids.find(item => item.title === 'Parasitology')?.getStore();

            if (!chemistryStore || !hematologyStore || !microbiologyStore || !parasitologyStore) {
                Ext4.Msg.alert('Error', 'There was an error getting the chemistry, hematology, microbiology or parasitology stores.  Please contact your administrator.');
            }

            Ext4.create('NBRI_EHR.window.LabResultsFileUpload', {
                targetGrid: grid,
                targetStore: grid.store,
                chemistryStore: chemistryStore,
                hematologyStore: hematologyStore,
                miscStore: miscStore,
                microbiologyStore: microbiologyStore,
                parasitologyStore: parasitologyStore
            }).show();
        }
    });
});