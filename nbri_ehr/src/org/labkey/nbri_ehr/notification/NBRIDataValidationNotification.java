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
package org.labkey.nbri_ehr.notification;

import org.labkey.api.data.Container;
import org.labkey.api.data.Sort;
import org.labkey.api.ehr.notification.AbstractDataValidationNotification;
import org.labkey.api.ehr.notification.DataValidationCheck;
import org.labkey.api.ehr.notification.DataValidationColumn;
import org.labkey.api.module.Module;

import java.util.List;

public class NBRIDataValidationNotification extends AbstractDataValidationNotification
{
    public NBRIDataValidationNotification(Module owner)
    {
        super(owner);
    }

    @Override
    public String getDescription()
    {
        return "Daily notification listing alive animals without exactly one active protocol assignment, project assignment, and housing location";
    }

    @Override
    protected boolean sendWhenNoIssues()
    {
        return true;
    }

    @Override
    protected List<DataValidationCheck> getChecks(Container c)
    {
        return List.of(DataValidationCheck.builder("Assignments and Housing", "study", "dataValidationNotification")
                .description("Alive animals without exactly one active protocol assignment, project assignment, and housing location")
                .columns(DataValidationColumn.id("Id"),
                        DataValidationColumn.text("species", "Species"),
                        DataValidationColumn.text("protocols", "Active Protocols").flaggedBy("protocolsFlagged").emptyText("None"),
                        DataValidationColumn.text("projects", "Active Projects").flaggedBy("projectsFlagged").emptyText("None"),
                        DataValidationColumn.text("locations", "Housing Locations").flaggedBy("housingFlagged").emptyText("None"))
                .sort(new Sort("Id"))
                .build());
    }
}
