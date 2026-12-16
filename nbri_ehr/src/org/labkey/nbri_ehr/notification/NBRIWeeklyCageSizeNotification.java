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

import org.jetbrains.annotations.Nullable;
import org.labkey.api.data.Container;
import org.labkey.api.module.Module;
import org.labkey.api.security.User;

import java.util.Date;
import java.util.Set;

public class NBRIWeeklyCageSizeNotification extends NBRICageSizeNotification
{
    public NBRIWeeklyCageSizeNotification(Module owner)
    {
        super(owner);
    }

    @Override
    public String getName()
    {
        return "Weekly Cage Size Notification";
    }

    @Override
    public String getScheduleDescription()
    {
        return "Every Monday at 8:00 AM";
    }

    @Override
    public String getCronString()
    {
        return "0 0 8 ? * MON";
    }

    @Override
    public String getDescription()
    {
        return "Weekly notification of all animals whose cage does not meet cage size requirements";
    }

    @Override
    public String getEmailSubject(Container c)
    {
        return "Weekly Cage Size Report: " + getDateTimeFormat(c).format(new Date());
    }

    @Override
    protected String getIntro()
    {
        return "Below is a list of all animals whose cage does not meet cage size requirements.";
    }

    @Override
    protected @Nullable Set<String> getIdsToReport(Container c, User u)
    {
        return null;
    }
}
