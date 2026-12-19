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

import org.labkey.api.data.Container;
import org.labkey.api.ehr.EHRService;
import org.labkey.api.ehr.dataentry.DataEntryFormContext;
import org.labkey.api.ehr.dataentry.forms.AdminLinksFormType;
import org.labkey.api.ehr.security.EHRLocationEditPermission;
import org.labkey.api.module.Module;
import org.labkey.api.view.ActionURL;
import org.labkey.nbri_ehr.NBRI_EHRSchema;

import java.util.ArrayList;

public class NBRICageHoldsFormType extends AdminLinksFormType
{
    public NBRICageHoldsFormType(DataEntryFormContext ctx, Module owner)
    {
        super(ctx, owner, "Cage Holds", "Cage Holds", "Admin", new ArrayList<>());
    }

    @Override
    protected ActionURL dataEntryLink()
    {
        // ldk-updateQuery replaces the table's insert/update URLs with its generic editor, which skips the Cage Hold form.
        Container ehrContainer = EHRService.get().getEHRStudyContainer(getCtx().getContainer());
        ActionURL url = new ActionURL("query", "executeQuery", ehrContainer == null ? getCtx().getContainer() : ehrContainer);
        url.addParameter("schemaName", NBRI_EHRSchema.NAME);
        url.addParameter("query.queryName", "cageHolds");
        url.addParameter("query.sort", "-date");
        return url;
    }

    @Override
    public boolean isAvailable()
    {
        return (super.isAvailable() || getCtx().getContainer().hasPermission(getCtx().getUser(), EHRLocationEditPermission.class));
    }
}
