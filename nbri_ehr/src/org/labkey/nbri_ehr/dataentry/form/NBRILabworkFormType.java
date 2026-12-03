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
package org.labkey.nbri_ehr.dataentry.form;

import org.labkey.api.ehr.dataentry.DataEntryFormContext;
import org.labkey.api.ehr.security.EHRLabworkEntryPermission;
import org.labkey.api.ehr.security.EHRVeterinarianPermission;
import org.labkey.api.module.Module;
import org.labkey.api.view.template.ClientDependency;
import org.labkey.nbri_ehr.dataentry.section.NBRIAnimalDetailsFormSection;
import org.labkey.nbri_ehr.dataentry.section.NBRIClinpathRunsFormSection;
import org.labkey.nbri_ehr.dataentry.section.NBRILabworkFormSection;
import org.labkey.nbri_ehr.dataentry.section.NBRITaskFormSection;
import org.labkey.nbri_ehr.dataentry.section.TabPanelHeader;

import java.util.List;

public class NBRILabworkFormType extends NBRIBaseTaskFormType
{
    public static final String NAME = "Labwork";

    public NBRILabworkFormType(DataEntryFormContext ctx, Module owner)
    {
        super(ctx, owner, NAME, "Lab Results", "Lab Results", List.of(
                new NBRITaskFormSection(),
                new NBRIAnimalDetailsFormSection(),
                new NBRIClinpathRunsFormSection(),
                new TabPanelHeader(),
                new NBRILabworkFormSection("study", "chemistryResults", "Biochemistry", true, true),
                new NBRILabworkFormSection("study", "hematologyResults", "Hematology", true, true),
                new NBRILabworkFormSection("study", "microbiology", "Microbiology", true, true),
                new NBRILabworkFormSection("study", "parasitologyResults", "Parasitology", true, true),
                new NBRILabworkFormSection("study", "serology", "Serology", true, true),
                new NBRILabworkFormSection("study", "urinalysisResults", "Urinalysis", true, false),
                new NBRILabworkFormSection("study", "miscTests", "Misc Tests", true, false)
        ));

        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/window/CopyFromRunsTemplateWindow.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/buttons/labworkButtons.js"));
        addClientDependency(ClientDependency.supplierFromPath("nbri_ehr/data/StoreLoad.js"));
    }

    @Override
    protected boolean canInsert()
    {
        if (!getCtx().getContainer().hasPermission(getCtx().getUser(), EHRLabworkEntryPermission.class))
            return false;

        return super.canInsert();
    }

    @Override
    protected List<String> getButtonConfigs()
    {
        List<String> ret = super.getButtonConfigs();
        ret.add("LABWORK_VET_REVIEW");
        boolean isVet = getCtx().getContainer().hasPermission(getCtx().getUser(), EHRVeterinarianPermission.class);

        int idx = ret.indexOf("SUBMIT");
        ret.remove("SUBMIT");
        if (isVet)
        {
            if (idx > -1)
                ret.add(idx, "LABWORK_SUBMIT");
            else
                ret.add("LABWORK_SUBMIT");
        }

        return ret;
    }

    @Override
    protected List<String> getMoreActionButtonConfigs()
    {
        List<String> defaultButtons = super.getButtonConfigs();
        defaultButtons.remove("REVIEW");
        defaultButtons.remove("SUBMIT");

        return defaultButtons;
    }
}
