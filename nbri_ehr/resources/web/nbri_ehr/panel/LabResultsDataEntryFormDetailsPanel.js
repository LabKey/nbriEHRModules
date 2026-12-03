/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
Ext4.define('NBRI_EHR.panel.LabResultsDataEntryFormDetailsPanel', {
    extend: 'EHR.panel.DataEntryFormDetailsPanel',

    labResultQueries: ['hematologyResults', 'chemistryResults'],

    onLoad: function (results) {
        if (results.canRead === false) {
            this.removeAll();
            this.add({
                html: 'You do not have permission to read this type of form.',
                border: false
            });
            return;
        }

        var queries = [];
        var queryMap = {};
        Ext4.Array.forEach(results.form.sections, function (section) {
            if (section.queries) {
                Ext4.Array.forEach(section.queries, function (query) {
                    var key = query.schemaName + '.' + query.queryName;
                    if (!queryMap[key]) {
                        query.label = section.label;
                        query.serverStoreSort = section.serverStoreSort;
                        queries.push(query);
                        queryMap[key] = true;
                    }
                }, this);
            }
        }, this);

        var filterArray = [];
        var viewName = undefined;
        var navTitle = 'Details';

        if (this.taskId) {
            filterArray.push(LABKEY.Filter.create('taskid', this.taskId, LABKEY.Filter.Types.EQUAL));
            navTitle = 'Task Details';
        }
        if (this.requestId) {
            filterArray.push(LABKEY.Filter.create('requestid', this.requestId, LABKEY.Filter.Types.EQUAL));
            viewName = 'Requests';
            navTitle = 'Request Details';

            // for a request, show the edit button based on the QC status of the parent ehr.request record
            this.getParentRequestStatus(function (qcStateId, qcStateLabel) {
                this.showEditBtn(qcStateLabel, results.form.permissions);
            });
        }

        LDK.Assert.assertTrue('No filter array applied in DataEntryFormDetailsPanel', filterArray.length > 0);
        LABKEY.NavTrail.setTrail(navTitle, null, navTitle, true, false);

        Ext4.Array.forEach(queries, function (q) {
            var id = LABKEY.Utils.id();
            var isPrimaryCmp = q.schemaName === 'ehr' && (q.queryName === 'requests' || q.queryName === 'tasks');

            Ext4.get('detailsParent').createChild({id: id, tag: 'div', style: 'margin-bottom: 20px;'});

            var qwp = new LABKEY.QueryWebPart({
                renderTo: id,
                title: LABKEY.Utils.encodeHtml(q.label),
                frame: isPrimaryCmp ? 'portal' : 'dialog',
                schemaName: q.schemaName,
                queryName: q.queryName,
                viewName: this.labResultQueries.indexOf(q.queryName) !== -1 ? 'Plus Ref Range' : viewName,
                filters: filterArray,
                //note: changed to removeableSort so it will take priority over any view-based sorts
                removeableSort: viewName === undefined ? q.serverStoreSort : undefined,
                success: this.onDataRegionLoad,
                scope: this
            });
        }, this);

        this.showEditBtn('Completed', results.form.permissions);

        this.removeAll();
    }
});

