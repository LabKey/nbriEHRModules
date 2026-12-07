/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
Ext4.define('NBRI_EHR.data.ClinpathRunsClientStore', {
    extend: 'EHR.data.ClinpathRunsClientStore',

    onAddRecord: function(store, records){
        Ext4.each(records, function(record){
            this.onRecordUpdate(record, ['servicerequested']);
        }, this);
    },

    getLabworkServicesStore: function(){
        if (NBRI_EHR._labworkServicesStore)
            return NBRI_EHR._labworkServicesStore;

        var storeId = ['ehr_lookups', 'labwork_services', 'servicename', 'servicename'].join('||');

        NBRI_EHR._labworkServicesStore = Ext4.create('LABKEY.ext4.Store', {
            type: 'labkey-store',
            schemaName: 'ehr_lookups',
            queryName: 'labwork_services',
            sort: 'chargetype,servicename,outsidelab',
            columns: 'chargetype,collectionmethod,container,dataset,datedisabled,method,outsidelab,rowid,servicename,tissue,dataset/category',
            storeId: storeId,
            autoLoad: true
        });

        return NBRI_EHR._labworkServicesStore;
    },

    onRecordUpdate: function(record, modifiedFieldNames){
        var store = this.getLabworkServicesStore();
        if (record.get('servicerequested')){
            modifiedFieldNames = modifiedFieldNames || [];

            if (!store){
                LDK.Utils.logToServer({
                    message: 'Unable to find lookup store in ClinpathRunsClientStore'
                });
                console.error('Unable to find lookup store in ClinpathRunsClientStore');

                return;
            }

            var lookupRecIdx = store.findExact('servicename', record.get('servicerequested'));
            if (lookupRecIdx == -1){
                LDK.Utils.logToServer({
                    message: 'Unable to find lookup record in ClinpathRunsClientStore'
                });
                console.error('Unable to find lookup record in ClinpathRunsClientStore');

                return;
            }

            var lookupRec = store.getAt(lookupRecIdx);
            var params = {};
            if (lookupRec.get('dataset'))
                params.type = lookupRec.get('dataset');

            if (lookupRec.get('dataset/category'))
                params['type/category'] = lookupRec.get('dataset/category');

            if (modifiedFieldNames.indexOf('servicerequested') > -1 && lookupRec.get('tissue')){
                params.tissue = lookupRec.get('tissue');
            }

            if (!LABKEY.Utils.isEmptyObj(params)){
                record.beginEdit();
                record.set(params);
                record.endEdit(true);
            }
        }

        //also cascade update children if Id/date changes
        if (modifiedFieldNames && (modifiedFieldNames.indexOf('Id') > -1 || modifiedFieldNames.indexOf('project') > -1)){
            if (record.get('objectid')){
                if (!this.storeCollection){
                    LDK.Utils.logError('this.storeCollection is null in ClinpathRunsClientStore');
                    return;
                }

                this.storeCollection.clientStores.each(function(cs){
                    if (cs.storeId == this.storeId){
                        return;
                    }

                    var hasProject = cs.getFields().get('project') != null;
                    var hasChanges = false;

                    if (cs.getFields().get('runid')){
                        if (cs.getFields().get('Id') || cs.getFields().get('project')){
                            cs.each(function(r){
                                if (r.get('runid') === record.get('objectid')){
                                    var obj = {};
                                    if (hasProject && r.get('project') !== record.get('project')){
                                        obj.project = record.get('project');
                                    }

                                    if (r.get('Id') !== record.get('Id')){
                                        obj.Id = record.get('Id');
                                    }

                                    if (!Ext4.Object.isEmpty(obj)){
                                        r.beginEdit();
                                        r.set(obj);
                                        r.endEdit(true);
                                        hasChanges = true;
                                    }
                                }
                            }, this);
                        }
                    }

                    if (hasChanges){
                        cs.fireEvent('datachanged', cs);
                    }
                }, this);
            }
        }
    }
});