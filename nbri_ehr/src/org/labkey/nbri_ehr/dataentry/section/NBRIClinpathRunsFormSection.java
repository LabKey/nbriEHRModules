/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.labkey.nbri_ehr.dataentry.section;

import org.labkey.api.data.TableInfo;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.query.FieldKey;
import org.labkey.api.view.template.ClientDependency;

import java.util.ArrayList;
import java.util.List;

public class NBRIClinpathRunsFormSection extends BaseFormSection
{
    public NBRIClinpathRunsFormSection()
    {
        super("study", "Clinpath Runs", "Work-Up", EHRService.FORM_SECTION_LOCATION.Body);
        setClientStoreClass("NBRI_EHR.data.ClinpathRunsClientStore");
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/buttons/labworkButtons.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/window/LabResultsFileUpload.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/window/SerologyResultsFileUpload.js"));
        addClientDependency(ClientDependency.supplierFromPath("ehr/data/ClinpathRunsClientStore.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/data/ClinpathRunsClientStore.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/field/LabPanelCombo.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/model/sources/ClinPathRuns.js"));
        addConfigSource("ClinPathRuns");
    }

    @Override
    public List<String> getTbarButtons()
    {
        List<String> defaultButtons = new ArrayList<>(super.getTbarButtons());
        defaultButtons.remove("NBRICOPYFROMSECTION");

        int idx = 0;
        if (defaultButtons.contains("DELETERECORD"))
        {
            idx = defaultButtons.indexOf("DELETERECORD");
            defaultButtons.remove("DELETERECORD");
        }

        defaultButtons.add(idx, "PANELDELETE");
        defaultButtons.add(idx, "LABRESULTS_FILE_UPLOAD");
        defaultButtons.add(idx, "SEROLOGY_RESULTS_FILE_UPLOAD");

        return defaultButtons;
    }

    @Override
    protected List<FieldKey> getFieldKeys(TableInfo ti)
    {
        List<FieldKey> keys = super.getFieldKeys(ti);
        keys.add(FieldKey.fromString("type/category"));

        return keys;
    }
}
