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
package org.labkey.nbri_ehr.buttons;

import org.labkey.api.data.RenderContext;
import org.labkey.api.data.TableInfo;
import org.labkey.api.data.UserDefinedButtonConfig;
import org.labkey.api.ldk.table.SimpleButtonConfigFactory;
import org.labkey.api.module.Module;
import org.labkey.api.security.permissions.DeletePermission;
import org.labkey.api.util.PageFlowUtil;
import org.labkey.api.view.DisplayElement;
import org.labkey.api.view.template.ClientDependency;

import java.util.List;

/**
 * Takes the place of the standard Delete on a death or departure grid, so the confirmation can say which records the
 * delete reopens and which necropsy data it leaves behind.
 */
public class DeathDepartureDeleteButton extends SimpleButtonConfigFactory
{
    private static final String DELETE = "Delete";

    public DeathDepartureDeleteButton(Module owner, String queryName)
    {
        super(owner, DELETE, "NBRI_EHR.DeathDepartureDeleteButton.deleteSelected(dataRegion, " + PageFlowUtil.jsString(queryName) + ");",
                List.of(ClientDependency.supplierFromPath("nbri_ehr/buttons/deathDepartureDeleteButton.js")));
        setPermission(DeletePermission.class);
    }

    @Override
    public UserDefinedButtonConfig createBtn(TableInfo ti)
    {
        UserDefinedButtonConfig btn = new UserDefinedButtonConfig()
        {
            // Only EHR's Edit Records page has a standard Delete; a plain grid gets no delete button at all
            @Override
            public DisplayElement createButton(RenderContext ctx, List<DisplayElement> originalButtons)
            {
                DisplayElement standardDelete = originalButtons.stream()
                        .filter(button -> DELETE.equals(button.getCaption()))
                        .findFirst()
                        .orElse(null);
                if (standardDelete == null)
                    return null;

                // studyData.query.xml lists the standard Delete as a built-in item, so it can't be replaced by caption: hide it and sit beside it
                standardDelete.setVisible(false);
                return super.createButton(ctx, originalButtons);
            }
        };
        btn.setText(DELETE);
        btn.setInsertAfter(DELETE);
        btn.setIconCls("trash");
        btn.setOnClick(getJsHandler(ti));
        btn.setPermission(DeletePermission.class);
        btn.setRequiresSelection(true);
        return btn;
    }
}
