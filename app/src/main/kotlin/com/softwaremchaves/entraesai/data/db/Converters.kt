package com.softwaremchaves.entraesai.data.db

import androidx.room.TypeConverter
import java.time.LocalDate
import java.time.YearMonth

// O Room só sabe gravar tipos primitivos; estes conversores traduzem as datas para texto ISO.
class Converters {
    @TypeConverter fun yearMonthToText(value: YearMonth?): String? = value?.toString()
    @TypeConverter fun textToYearMonth(value: String?): YearMonth? = value?.let(YearMonth::parse)
    @TypeConverter fun localDateToText(value: LocalDate?): String? = value?.toString()
    @TypeConverter fun textToLocalDate(value: String?): LocalDate? = value?.let(LocalDate::parse)
}
