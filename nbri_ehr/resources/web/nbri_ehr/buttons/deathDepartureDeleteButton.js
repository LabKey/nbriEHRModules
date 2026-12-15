/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
// the query grid loads without Ext4
window.NBRI_EHR = window.NBRI_EHR || {};

NBRI_EHR.DeathDepartureDeleteButton = {
    PATHOLOGY_DATASETS: {
        necropsyRequest: 'Necropsy Request',
        necropsy: 'Necropsy',
        grossPathology: 'Gross Pathology',
        tissueMeasurements: 'Tissue Measurements',
        tissueDisposition: 'Tissue Disposition',
        preliminaryDiagnoses: 'Preliminary Diagnoses',
        histology: 'Histology',
        finalDiagnoses: 'Final Diagnoses',
        necropsyFinal: 'Necropsy Final'
    },

    // Deleting a death or departure reopens the records it closed; necropsy and pathology data is left for the user to scrub.
    deleteSelected: function(dataRegion, queryName){
        var lsids = dataRegion ? dataRegion.getChecked() : [];
        if (!lsids.length){
            LABKEY.Utils.alert('Error', 'Please select one or more records.');
            return;
        }

        var me = this;
        LABKEY.Query.selectRows({
            schemaName: 'study',
            queryName: queryName,
            columns: 'Id',
            filterArray: [LABKEY.Filter.create('lsid', lsids.join(';'), LABKEY.Filter.Types.IN)],
            success: function(results){
                var ids = [];
                results.rows.forEach(function(row){
                    if (row.Id && ids.indexOf(row.Id) === -1)
                        ids.push(row.Id);
                });
                me.findPathologyData(ids, function(found){
                    me.confirmAndDelete(dataRegion, queryName, lsids, found);
                });
            },
            failure: me.onFailure
        });
    },

    findPathologyData: function(ids, callback){
        if (!ids.length){
            callback([]);
            return;
        }

        var idList = ids.map(LABKEY.Query.sqlStringLiteral).join(', ');
        var sql = Object.keys(this.PATHOLOGY_DATASETS).map(function(queryName){
            return "SELECT DISTINCT Id, '" + queryName + "' AS queryName FROM study." + queryName + " WHERE Id IN (" + idList + ")";
        }).join(' UNION ');

        LABKEY.Query.executeSql({
            schemaName: 'study',
            sql: sql,
            success: function(results){
                callback(results.rows);
            },
            failure: this.onFailure
        });
    },

    confirmAndDelete: function(dataRegion, queryName, lsids, pathologyRows){
        var msg = 'Are you sure you want to delete the selected record' + (lsids.length > 1 ? 's' : '') + '? '
                + 'The housing, assignment and other records closed on this date will be reopened.';

        if (pathologyRows.length){
            var byId = {};
            pathologyRows.forEach(function(row){
                byId[row.Id] = byId[row.Id] || [];
                byId[row.Id].push(this.PATHOLOGY_DATASETS[row.queryName]);
            }, this);

            msg += '\n\nNecropsy and pathology data exists and will NOT be removed. You will have to scrub it manually:\n';
            Object.keys(byId).sort().forEach(function(id){
                msg += '\n' + id + ': ' + byId[id].join(', ');
            });
            msg += '\n\nDo you want to proceed?';
        }

        if (!window.confirm(msg))
            return;

        LABKEY.Query.deleteRows({
            schemaName: 'study',
            queryName: queryName,
            rows: lsids.map(function(lsid){ return {lsid: lsid}; }),
            success: function(){
                dataRegion.clearSelected();
                dataRegion.refresh();
            },
            failure: this.onFailure
        });
    },

    onFailure: function(error){
        LABKEY.Utils.alert('Error', error && error.exception ? error.exception : 'An error occurred.');
    }
};
