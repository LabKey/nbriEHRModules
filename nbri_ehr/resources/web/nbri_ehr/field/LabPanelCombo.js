/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
/**
 * This creates a combobox suitable to display lab panels.  It is a 2-part field, where the top combo allows you to
 * select the category of panel.  When a category is picked, the bottom combo loads that subset of panels.  This is designed as
 * a mechanism to support more manageable sets of allowable values for lab panels.  It is heavily tied to ehr_lookups.labwork_services.
 *
 */
Ext4.define('NBRI_EHR.field.LabPanelCombo', {
    extend: 'Ext.form.field.ComboBox',
    alias: 'widget.nbri_ehr-labpanelcombo',

    activeSubset: null,

    initComponent: function(){
        this.getLabPanelStore();
        this.activeSubset = this.defaultSubset;

        Ext4.apply(this, {
            trigger2Cls: Ext4.form.field.ComboBox.prototype.triggerCls,
            onTrigger2Click: Ext4.form.field.ComboBox.prototype.onTriggerClick,
            trigger1Cls: 'x4-form-search-trigger',
            xtype: 'labkey-combo',
            queryMode: 'local',
            name: this.name,
            labPanelStore: this.labPanelStore,
            displayField: 'servicename',
            valueField: 'servicename',
            forceSelection: true,
            caseSensitive: false,
            anyMatch: true,
            store: {
                type: 'labkey-store',
                schemaName: 'ehr_lookups',
                storeId: 'labPanel_' + this.id,
                queryName: 'labwork_services',
                columns: 'servicename,dataset,dataset/sort_order,dataset/category',
                sort: 'dataset/sort_order,dataset,servicename',
                autoLoad: true,
                listeners: {
                    scope: this,
                    delay: 100,
                    load: function(s){
                        if (this.activeSubset)
                            this.applyFilter(this.activeSubset);
                    }
                }
            }
        });

        this.callParent(arguments);

        this.on('render', function(field){
            Ext4.QuickTips.register({
                target: field.triggerEl.elements[0],
                text: 'Click to change the panel subset'
            });
        }, this);
    },

    validateBlur: function(){
        return !this.window;
    },

    onTrigger1Click: function(){
        var cfg = this.getFilterComboCfg();
        cfg.value = this.activeSubset || cfg.value;

        this.window = Ext4.create('Ext.window.Window', {
            title: 'Choose Panel Category',
            modal: true,
            closeAction: 'destroy',
            width: 410,
            bodyStyle: 'padding: 5px;',
            items: [{
                html: 'Select a category below to only show that type of panels in the form drop down or select All to show all panels. Please note that the panel field in the form will filter down the list of procedures as you begin typing.',
                border: false,
                style: 'padding-bottom: 10px;'
            }, cfg],
            buttons: [{
                text: 'Submit',
                scope: this,
                handler: function(btn){
                    var win = btn.up('window');
                    var val = win.down('#filterCombo').getValue();
                    if (!val){
                        Ext4.Msg.alert('Error', 'Must choose a panel subset');
                        return;
                    }

                    win.close();
                    this.window = null;
                    this.applyFilter(val);
                }
            },{
                text: 'Close',
                scope: this,
                handler: function(btn){
                    var win = btn.up('window');
                    win.close();
                    this.window = null;
                }
            }]

        }).show();
    },

    ensureRecord: function(val){
        if (this.isDestroyed){
            return;
        }

        if (!this.store){
            LDK.Assert.assertNotEmpty('this.store is null in LabPanelCombo.ensureRecord()', this.store);
        }

        var recIdx = this.store.findExact('value', val);
        if (recIdx == -1){
            recIdx = this.labPanelStore.findExact('value', val);

            if (recIdx != -1){
                if (this.store.isLoading()){
                    var me = this;
                    this.store.on('load', function(){
                        me.ensureRecord(val);
                    }, me, {single: true});
                }
                else {
                    this.store.add(this.labPanelStore.getAt(recIdx));
                }
            }
            else if (this.labPanelStore.isLoading()){
                var me = this;
                me.labPanelStore.on('load', function(){
                    me.ensureRecord(val);
                    //NOTE: if the value becomes NULL, it is likely because a user clicked on the combo prior to store loading.
                    if (!me.getValue()) {
                        me.setValue(val);
                    }
                }, me, {single: true});
            }
        }
    },

    getLabPanelStore: function(){
        if (this.labPanelStore)
            return this.labPanelStore;

        this.labPanelStore = EHR.DataEntryUtils.getLabworkServicesStore();

        if (!this.labPanelStore.loading){
            if (this.activeSubset)
                this.applyFilter(this.activeSubset);
        }

        this.mon(this.labPanelStore, 'load', function(){
            if (this.activeSubset)
                this.applyFilter(this.activeSubset);
        }, this);

        return this.labPanelStore;
    },

    setValue: function(val){
        if (Ext4.isString(val)) {
            this.ensureRecord(val);
        }
        else if (Ext4.isArray(val) && val.length == 1 && val[0].isModel) {
            this.ensureRecord(val[0].get('code'));
        }
        else if (Ext4.isObject(val) && val.code){
            this.ensureRecord(val.code);
        }

        this.callOverridden(arguments);
    },

    getFilterComboCfg: function(){
        return {
            xtype: 'combo',
            itemId: 'filterCombo',
            emptyText: 'Pick panel category...',
            typeAhead: true,
            isFormField: false,
            fieldLabel: 'Choose Category',
            labelWidth: 120,
            width: 380,
            valueField: 'value',
            displayField: 'value',
            queryMode: 'local',
            initialValue: this.activeSubset,
            value: this.activeSubset,
            nullCaption: 'All',
            store: {
                type: 'labkey-store',
                schemaName: 'ehr_lookups',
                queryName: 'clinpath_types',
                sort: 'sort_order, value',
                autoLoad: true,
                listeners: {
                    scope: this,
                    load: function(s){
                        s.add({value: 'All', value: 'All'});
                    }
                }
            }
        };
    },

    applyFilter: function(subset){
        var code = this.getValue();
        this.activeSubset = subset;

        if (this.labPanelStore.loading || this.isDestroyed){
            return;
        }

        LDK.Assert.assertNotEmpty('LabPanelCombo.applyFilter() called w/ a null store', this.store);
        if (!this.store){
            return;
        }

        this.store.removeAll();

        var records = [];
        if (!subset || subset == 'All'){
            records = this.labPanelStore.getRange();
        }
        else {
            var re = new RegExp('(,|^)' + subset + '(,|$)');
            this.labPanelStore.each(function(r){
                if (r.get('dataset') && r.get('dataset').match(re))
                    records.push(r);
            }, this);
        }

        this.store.add(records);
        if (code)
            this.ensureRecord(code);
    }
});
