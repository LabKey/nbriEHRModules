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

import org.labkey.api.ehr.EHRService;
import org.labkey.api.view.template.ClientDependency;

import java.util.ArrayList;
import java.util.List;

public class NBRILabworkFormSection extends BaseFormSection
{
    private final boolean _allowPanelEdit;

    public NBRILabworkFormSection(String schemaName, String queryName, String label, boolean allowPanelEdit, boolean refRanges)
    {
        super(schemaName, queryName, label, EHRService.FORM_SECTION_LOCATION.Tabs, true, false);
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/buttons/labworkButtons.js"));
        addClientDependency(ClientDependency.supplierFromPath("ehr/data/LabworkResultsStore.js"));
        addClientDependency(ClientDependency.supplierFromPath("ehr/window/LabworkPanelEditWindow.js"));

        if (refRanges)
        {
            addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/model/sources/LabworkChild.js"));
            addConfigSource("LabworkChild");
        }

        setClientStoreClass("EHR.data.LabworkResultsStore");
        setTemplateMode(TEMPLATE_MODE.NONE);
        _allowPanelEdit = allowPanelEdit;
    }

    @Override
    public List<String> getTbarButtons()
    {
        List<String> defaultButtons = new ArrayList<>(super.getTbarButtons());
        defaultButtons.remove("ADDANIMALS");
        defaultButtons.remove("NBRI_ADDANIMALS");
        defaultButtons.remove("GUESSPROJECT");

        if (defaultButtons.contains("ADDRECORD"))
        {
            int idx = defaultButtons.indexOf("ADDRECORD");
            defaultButtons.remove("ADDRECORD");
            defaultButtons.add(idx, "LABWORKADD");
        }

        if (_allowPanelEdit)
            defaultButtons.add("EDIT_AS_PANEL");

        return defaultButtons;
    }
}
