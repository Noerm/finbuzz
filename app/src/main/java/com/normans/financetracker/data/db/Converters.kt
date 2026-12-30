package com.normans.financetracker.data.db

import androidx.room.TypeConverter
import com.normans.financetracker.domain.AccountType
import com.normans.financetracker.domain.MatcherKind
import com.normans.financetracker.domain.ReviewReason
import com.normans.financetracker.domain.ThemeSetting
import com.normans.financetracker.domain.TxSource
import com.normans.financetracker.domain.TxType
import com.normans.financetracker.domain.WeekStart
import java.time.Instant
import java.time.LocalDate

class Converters {
    @TypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter fun dateToEpochDay(value: LocalDate?): Long? = value?.toEpochDay()
    @TypeConverter fun epochDayToDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)

    @TypeConverter fun typeToString(value: TxType?): String? = value?.stored
    @TypeConverter fun stringToType(value: String?): TxType? = value?.let(TxType::from)

    @TypeConverter fun sourceToString(value: TxSource?): String? = value?.stored
    @TypeConverter fun stringToSource(value: String?): TxSource? = value?.let(TxSource::from)

    @TypeConverter fun reasonToString(value: ReviewReason?): String? = value?.stored
    @TypeConverter fun stringToReason(value: String?): ReviewReason? = value?.let(ReviewReason::from)

    @TypeConverter fun themeToString(value: ThemeSetting?): String? = value?.stored
    @TypeConverter fun stringToTheme(value: String?): ThemeSetting? = value?.let(ThemeSetting::from)

    @TypeConverter fun accountTypeToString(value: AccountType?): String? = value?.stored
    @TypeConverter fun stringToAccountType(value: String?): AccountType? = value?.let(AccountType::from)

    @TypeConverter fun matcherKindToString(value: MatcherKind?): String? = value?.stored
    @TypeConverter fun stringToMatcherKind(value: String?): MatcherKind? = value?.let(MatcherKind::from)

    @TypeConverter fun weekToString(value: WeekStart?): String? = value?.stored
    @TypeConverter fun stringToWeek(value: String?): WeekStart? = value?.let(WeekStart::from)
}
