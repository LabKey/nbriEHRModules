/*
 * Copyright (c) 2026 LabKey Corporation
 *
 * Licensed under the Apache License, Version 2.0: http://www.apache.org/licenses/LICENSE-2.0
 */
package org.labkey.nbri_ehr.demographics;

import org.labkey.api.data.ColumnInfo;
import org.labkey.api.data.Results;
import org.labkey.api.ehr.demographics.AbstractDemographicsProvider;
import org.labkey.api.ehr.table.DurationColumn;
import org.labkey.api.module.Module;
import org.labkey.api.query.FieldKey;

import java.sql.SQLException;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class AgeDemographicsProvider extends AbstractDemographicsProvider
{
    private static final FieldKey AGE_KEY = FieldKey.fromString("Id/age/yearsAndMonthsAndDays");

    public AgeDemographicsProvider(Module owner)
    {
        super(owner, "study", "demographics");
    }

    @Override
    public String getName()
    {
        return "Age (Years, Months, and Days)";
    }

    @Override
    protected Collection<FieldKey> getFieldKeys()
    {
        return Set.of(FieldKey.fromString("Id"), FieldKey.fromString("birth"), FieldKey.fromString("lastDayAtCenter"), AGE_KEY);
    }

    @Override
    public Collection<String> getKeysToTest()
    {
        // changes daily
        Set<String> keys = new HashSet<>(super.getKeysToTest());
        keys.remove(AGE_KEY.toString());

        return keys;
    }

    @Override
    protected void processRow(Results rs, Map<FieldKey, ColumnInfo> cols, Map<String, Object> map) throws SQLException
    {
        super.processRow(rs, cols, map);

        // The column is formatted by its display column, so the query returns only its raw ageInYears
        DurationColumn ageColumn = new DurationColumn(cols.get(AGE_KEY), "birth", "lastDayAtCenter", "yy:MM:dd");
        ageColumn.setDropTime(true);
        map.put(AGE_KEY.toString(), ageColumn.getFormattedDuration((Date) map.get("birth"), (Date) map.get("lastDayAtCenter")));
    }
}
