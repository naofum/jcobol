/*
 * Copyright 2026 Naofumi Fukue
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
package io.github.naofum.jcobol.runtime;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * A small set of COBOL intrinsic functions supported by the PoC.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolIntrinsic {

    private CobolIntrinsic() {
    }

    public static String upperCase(String value) {
        return value.toUpperCase(Locale.ROOT);
    }

    public static String lowerCase(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    public static String trim(String value) {
        return value.trim();
    }

    public static String trimLeading(String value) {
        int index = 0;
        while (index < value.length() && value.charAt(index) == ' ') {
            index++;
        }
        return value.substring(index);
    }

    public static String trimTrailing(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ' ') {
            end--;
        }
        return value.substring(0, end);
    }

    public static String currentDate() {
        OffsetDateTime now = OffsetDateTime.now();
        String offset = now.getOffset().getId().replace(":", "");
        if (offset.equals("Z")) {
            offset = "+0000";
        }
        if (offset.length() == 3) {
            offset += "00";
        }
        return now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format(Locale.ROOT, "%02d", now.getNano() / 10_000_000)
                + offset;
    }

    public static int length(String value) {
        return value.length();
    }

    public static int storedCharLength(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ' ') {
            end--;
        }
        return end;
    }

    public static String reverse(String value) {
        return new StringBuilder(value).reverse().toString();
    }

    public static String concatenate(String... values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            result.append(value);
        }
        return result.toString();
    }

    public static BigDecimal numval(String value) {
        String text = value.trim();
        if (text.isEmpty()) {
            return BigDecimal.ZERO;
        }
        boolean negative = false;
        if (text.startsWith("+") || text.startsWith("-")) {
            negative = text.startsWith("-");
            text = text.substring(1).trim();
        }
        if (text.endsWith("+") || text.endsWith("-")) {
            negative = negative || text.endsWith("-");
            text = text.substring(0, text.length() - 1).trim();
        }
        if (text.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal result = new BigDecimal(text.replace(",", ""));
        return negative ? result.negate() : result;
    }

    public static BigDecimal numvalc(String value) {
        return numvalc(value, null);
    }

    public static BigDecimal numvalc(String value, String currencySymbol) {
        String text = value;
        if (currencySymbol != null && !currencySymbol.isEmpty()) {
            text = text.replace(currencySymbol, "");
        }
        text = text.trim();
        if (text.isEmpty()) {
            return BigDecimal.ZERO;
        }
        boolean negative = false;
        if (text.startsWith("(") && text.endsWith(")")) {
            negative = true;
            text = text.substring(1, text.length() - 1);
        }
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.endsWith("CR") || upper.endsWith("DB")) {
            negative = true;
            text = text.substring(0, text.length() - 2);
        }
        StringBuilder number = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (Character.isDigit(character) || character == '.') {
                number.append(character);
            } else if (character == '-' && number.length() == 0) {
                negative = true;
            } else if (character == '-') {
                negative = true;
            } else if (character == '+' && number.length() == 0) {
                // positive sign
            }
        }
        if (number.length() == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal parsed = new BigDecimal(number.toString());
        return negative ? parsed.negate() : parsed;
    }

    public static BigDecimal abs(BigDecimal value) {
        return value.abs();
    }

    public static BigDecimal max(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MAX requires at least one value");
        }
        BigDecimal result = values[0];
        for (int i = 1; i < values.length; i++) {
            result = result.max(values[i]);
        }
        return result;
    }

    public static BigDecimal min(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MIN requires at least one value");
        }
        BigDecimal result = values[0];
        for (int i = 1; i < values.length; i++) {
            result = result.min(values[i]);
        }
        return result;
    }

    public static String maxText(String... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MAX requires at least one value");
        }
        String result = values[0];
        for (int i = 1; i < values.length; i++) {
            if (CobolCollating.compare(values[i], result) > 0) {
                result = values[i];
            }
        }
        return result;
    }

    public static String minText(String... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MIN requires at least one value");
        }
        String result = values[0];
        for (int i = 1; i < values.length; i++) {
            if (CobolCollating.compare(values[i], result) < 0) {
                result = values[i];
            }
        }
        return result;
    }

    public static int ordMaxText(String... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("ORD-MAX requires at least one value");
        }
        int result = 1;
        for (int i = 1; i < values.length; i++) {
            if (CobolCollating.compare(values[i], values[result - 1]) > 0) {
                result = i + 1;
            }
        }
        return result;
    }

    public static int ordMinText(String... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("ORD-MIN requires at least one value");
        }
        int result = 1;
        for (int i = 1; i < values.length; i++) {
            if (CobolCollating.compare(values[i], values[result - 1]) < 0) {
                result = i + 1;
            }
        }
        return result;
    }

    public static BigDecimal annuity(BigDecimal rate, BigDecimal periods) {
        double i = rate.doubleValue();
        double n = periods.doubleValue();
        if (i == 0.0) {
            return BigDecimal.valueOf(1.0 / n);
        }
        return BigDecimal.valueOf(
                i / (1.0 - Math.pow(1.0 + i, -n)));
    }

    public static BigDecimal presentValue(BigDecimal rate, BigDecimal... amounts) {
        double i = rate.doubleValue();
        double total = 0.0;
        for (int index = 0; index < amounts.length; index++) {
            total += amounts[index].doubleValue() / Math.pow(1.0 + i, index + 1);
        }
        return BigDecimal.valueOf(total);
    }

    public static BigDecimal variance(BigDecimal... values) {
        if (values.length < 2) {
            return BigDecimal.ZERO;
        }
        double mean = 0.0;
        for (BigDecimal value : values) {
            mean += value.doubleValue();
        }
        mean /= values.length;
        double sum = 0.0;
        for (BigDecimal value : values) {
            double difference = value.doubleValue() - mean;
            sum += difference * difference;
        }
        return BigDecimal.valueOf(sum / values.length);
    }

    public static BigDecimal standardDeviation(BigDecimal... values) {
        return BigDecimal.valueOf(Math.sqrt(variance(values).doubleValue()));
    }

    /**
     * Returns the 1-based position of the maximum value. Ties keep the first position.
     */
    public static int ordMax(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("ORD-MAX requires at least one value");
        }
        int result = 0;
        for (int i = 1; i < values.length; i++) {
            if (values[i].compareTo(values[result]) > 0) {
                result = i;
            }
        }
        return result + 1;
    }

    /**
     * Returns the 1-based position of the minimum value. Ties keep the first position.
     */
    public static int ordMin(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("ORD-MIN requires at least one value");
        }
        int result = 0;
        for (int i = 1; i < values.length; i++) {
            if (values[i].compareTo(values[result]) < 0) {
                result = i;
            }
        }
        return result + 1;
    }

    public static BigDecimal sum(BigDecimal... values) {
        BigDecimal result = BigDecimal.ZERO;
        for (BigDecimal value : values) {
            result = result.add(value);
        }
        return result;
    }

    public static BigDecimal mean(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MEAN requires at least one value");
        }
        return sum(values).divide(
                BigDecimal.valueOf(values.length), 10, java.math.RoundingMode.HALF_UP);
    }

    public static BigDecimal median(BigDecimal... values) {
        if (values.length == 0) {
            throw new IllegalArgumentException("MEDIAN requires at least one value");
        }
        BigDecimal[] sorted = values.clone();
        java.util.Arrays.sort(sorted);
        int middle = sorted.length / 2;
        if (sorted.length % 2 == 1) {
            return sorted[middle];
        }
        return sorted[middle - 1].add(sorted[middle])
                .divide(BigDecimal.valueOf(2), 10, java.math.RoundingMode.HALF_UP);
    }

    public static BigDecimal range(BigDecimal... values) {
        return max(values).subtract(min(values));
    }

    public static BigDecimal midrange(BigDecimal... values) {
        return max(values).add(min(values))
                .divide(BigDecimal.valueOf(2), 10, java.math.RoundingMode.HALF_UP);
    }

    private static final LocalDate INTEGER_DATE_EPOCH = LocalDate.of(1600, 12, 31);
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter DAY_FORMAT =
            DateTimeFormatter.ofPattern("yyyyDDD");

    public static BigDecimal integerOfDate(BigDecimal value) {
        int date = value.intValueExact();
        LocalDate localDate = LocalDate.of(
                date / 10000, (date / 100) % 100, date % 100);
        return BigDecimal.valueOf(
                ChronoUnit.DAYS.between(INTEGER_DATE_EPOCH, localDate));
    }

    public static String dateOfInteger(BigDecimal value) {
        return INTEGER_DATE_EPOCH.plusDays(value.longValueExact()).format(DATE_FORMAT);
    }

    public static String dayOfInteger(BigDecimal value) {
        return INTEGER_DATE_EPOCH.plusDays(value.longValueExact()).format(DAY_FORMAT);
    }

    public static BigDecimal integerOfDay(BigDecimal value) {
        int day = value.intValueExact();
        LocalDate localDate = LocalDate.ofYearDay(day / 1000, day % 1000);
        return BigDecimal.valueOf(
                ChronoUnit.DAYS.between(INTEGER_DATE_EPOCH, localDate));
    }

    public static BigDecimal dateToYyyymmdd(BigDecimal value, BigDecimal window) {
        int date = value.intValueExact();
        int yy = date / 10000;
        int mm = date / 100 % 100;
        int dd = date % 100;
        int year = expandYear(yy, window.intValueExact());
        return BigDecimal.valueOf(year * 10000L + mm * 100L + dd);
    }

    public static BigDecimal dayToYyyyddd(BigDecimal value, BigDecimal window) {
        int day = value.intValueExact();
        int yy = day / 1000;
        int ddd = day % 1000;
        int year = expandYear(yy, window.intValueExact());
        return BigDecimal.valueOf(year * 1000L + ddd);
    }

    public static BigDecimal yearToYyyy(BigDecimal value, BigDecimal window) {
        return BigDecimal.valueOf(
                expandYear(value.intValueExact(), window.intValueExact()));
    }

    private static int expandYear(int yy, int window) {
        return yy < window ? 2000 + yy : 1900 + yy;
    }

    public static BigDecimal testNumval(String value) {
        return BigDecimal.valueOf(numvalCheck(value, false));
    }

    public static BigDecimal testNumvalc(String value) {
        return BigDecimal.valueOf(numvalCheck(value, true));
    }

    private static int numvalCheck(String value, boolean currency) {
        String text = value == null ? "" : value;
        int length = text.length();
        int i = skipSpaces(text, 0);
        boolean leadingSign = false;
        if (i < length && (text.charAt(i) == '+' || text.charAt(i) == '-')) {
            leadingSign = true;
            i = skipSpaces(text, i + 1);
        }
        if (currency && i < length && text.charAt(i) == '$') {
            i = skipSpaces(text, i + 1);
        }
        boolean digits = false;
        boolean point = false;
        while (i < length) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                digits = true;
            } else if (c == '.' && !point) {
                point = true;
            } else if (!(currency && c == ',' && !point && digits)) {
                break;
            }
            i++;
        }
        if (!digits) {
            return i < length ? i + 1 : length + 1;
        }
        i = skipSpaces(text, i);
        if (i < length && !leadingSign) {
            if (text.charAt(i) == '+' || text.charAt(i) == '-') {
                i = skipSpaces(text, i + 1);
            } else if (text.regionMatches(true, i, "CR", 0, 2)
                    || text.regionMatches(true, i, "DB", 0, 2)) {
                i = skipSpaces(text, i + 2);
            }
        }
        return i < length ? i + 1 : 0;
    }

    private static int skipSpaces(String text, int index) {
        while (index < text.length() && text.charAt(index) == ' ') {
            index++;
        }
        return index;
    }

    public static BigDecimal testDateYyyymmdd(BigDecimal value) {
        int date = value.setScale(0, java.math.RoundingMode.DOWN).intValue();
        int year = date / 10000;
        int month = date / 100 % 100;
        int day = date % 100;
        if (year < 1601 || year > 9999) {
            return BigDecimal.ONE;
        }
        if (month < 1 || month > 12) {
            return BigDecimal.valueOf(2);
        }
        if (day < 1 || day > java.time.YearMonth.of(year, month).lengthOfMonth()) {
            return BigDecimal.valueOf(3);
        }
        return BigDecimal.ZERO;
    }

    public static BigDecimal testDayYyyyddd(BigDecimal value) {
        int date = value.setScale(0, java.math.RoundingMode.DOWN).intValue();
        int year = date / 1000;
        int day = date % 1000;
        if (year < 1601 || year > 9999) {
            return BigDecimal.ONE;
        }
        if (day < 1 || day > java.time.Year.of(year).length()) {
            return BigDecimal.valueOf(2);
        }
        return BigDecimal.ZERO;
    }

    public static BigDecimal mod(BigDecimal dividend, BigDecimal divisor) {
        BigDecimal remainder = dividend.remainder(divisor);
        if (remainder.signum() != 0
                && remainder.signum() != divisor.signum()) {
            remainder = remainder.add(divisor);
        }
        return remainder;
    }

    public static BigDecimal rem(BigDecimal dividend, BigDecimal divisor) {
        return dividend.remainder(divisor);
    }

    public static BigDecimal sqrt(BigDecimal value) {
        if (value.signum() < 0) {
            throw new ArithmeticException("SQRT requires a non-negative value");
        }
        return BigDecimal.valueOf(Math.sqrt(value.doubleValue()));
    }

    public static BigDecimal e() {
        return BigDecimal.valueOf(Math.E);
    }

    public static BigDecimal pi() {
        return BigDecimal.valueOf(Math.PI);
    }

    public static BigDecimal log(BigDecimal value) {
        return BigDecimal.valueOf(Math.log(value.doubleValue()));
    }

    public static BigDecimal log10(BigDecimal value) {
        return BigDecimal.valueOf(Math.log10(value.doubleValue()));
    }

    public static BigDecimal exp(BigDecimal value) {
        return BigDecimal.valueOf(Math.exp(value.doubleValue()));
    }

    public static BigDecimal sin(BigDecimal value) {
        return BigDecimal.valueOf(Math.sin(value.doubleValue()));
    }

    public static BigDecimal cos(BigDecimal value) {
        return BigDecimal.valueOf(Math.cos(value.doubleValue()));
    }

    public static BigDecimal tan(BigDecimal value) {
        return BigDecimal.valueOf(Math.tan(value.doubleValue()));
    }

    public static BigDecimal asin(BigDecimal value) {
        return BigDecimal.valueOf(Math.asin(value.doubleValue()));
    }

    public static BigDecimal acos(BigDecimal value) {
        return BigDecimal.valueOf(Math.acos(value.doubleValue()));
    }

    public static BigDecimal atan(BigDecimal value) {
        return BigDecimal.valueOf(Math.atan(value.doubleValue()));
    }

    public static BigDecimal integer(BigDecimal value) {
        return value.setScale(0, java.math.RoundingMode.FLOOR);
    }

    public static BigDecimal integerPart(BigDecimal value) {
        return value.setScale(0, java.math.RoundingMode.DOWN);
    }

    public static BigDecimal sign(BigDecimal value) {
        return BigDecimal.valueOf(value.signum());
    }

    public static BigDecimal ord(String value) {
        if (value == null || value.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(value.codePointAt(0) + 1L);
    }

    public static String character(BigDecimal value) {
        int codePoint = value.intValueExact() - 1;
        if (!Character.isValidCodePoint(codePoint)) {
            throw new IllegalArgumentException("Invalid code point: " + codePoint);
        }
        return new String(Character.toChars(codePoint));
    }

    public static String substitute(String source, String... replacements) {
        return CobolString.substitute(source, replacements);
    }

    public static String hexOf(String value) {
        return CobolString.hexOf(value);
    }

    public static String hexToChar(String value) {
        return CobolString.hexToChar(value);
    }

    public static double random() {
        return java.util.concurrent.ThreadLocalRandom.current().nextDouble();
    }

    public static double random(BigDecimal seed) {
        return new java.util.Random(seed.longValue()).nextDouble();
    }

    public static BigDecimal factorial(BigDecimal value) {
        int number;
        try {
            number = value.intValueExact();
        } catch (ArithmeticException e) {
            throw new ArithmeticException("FACTORIAL requires an integer: " + value);
        }
        if (number < 0) {
            throw new ArithmeticException("FACTORIAL requires a non-negative value");
        }
        BigDecimal result = BigDecimal.ONE;
        for (int i = 2; i <= number; i++) {
            result = result.multiply(BigDecimal.valueOf(i));
        }
        return result;
    }
}
