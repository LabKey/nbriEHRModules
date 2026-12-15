/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
// the query grid loads without Ext4
window.NBRI_EHR = window.NBRI_EHR || {};

NBRI_EHR.DeathDepartureDeleteButton = {
    PATHOLOGY_DATASETS: ['necropsyRequest', 'necropsy', 'grossPathology', 'tissueMeasurements', 'tissueDisposition',
        'preliminaryDiagnoses', 'histology', 'finalDiagnoses', 'necropsyFinal'],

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
                me.findIdsWithPathologyData(ids, function(pathologyIds){
                    me.confirmAndDelete(dataRegion, queryName, lsids, pathologyIds);
                });
            },
            failure: me.onFailure
        });
    },

    findIdsWithPathologyData: function(ids, callback){
        if (!ids.length){
            callback([]);
            return;
        }

        var idList = ids.map(LABKEY.Query.sqlStringLiteral).join(', ');
        var sql = this.PATHOLOGY_DATASETS.map(function(queryName){
            return "SELECT Id FROM study." + queryName + " WHERE Id IN (" + idList + ")";
        }).join(' UNION ');

        LABKEY.Query.executeSql({
            schemaName: 'study',
            sql: sql,
            success: function(results){
                callback(results.rows.map(function(row){ return row.Id; }).sort());
            },
            failure: this.onFailure
        });
    },

    confirmAndDelete: function(dataRegion, queryName, lsids, pathologyIds){
        var msg = 'Are you sure you want to delete the selected record' + (lsids.length > 1 ? 's' : '') + '? '
                + 'The housing, assignment and other records closed on this date will be reopened.';

        if (pathologyIds.length){
            msg += '\n\nNecropsy and pathology data exists for these animals and will NOT be removed. You will have to scrub it manually:\n\n'
                    + pathologyIds.join(', ')
                    + '\n\nDo you want to proceed?';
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
