package com.kursbul.api.util.export;

import java.util.List;
import javax.xml.namespace.QName;
import org.apache.poi.ss.usermodel.ConditionalFormattingThreshold;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xddf.usermodel.XDDFColor;
import org.apache.poi.xddf.usermodel.XDDFLineProperties;
import org.apache.poi.xddf.usermodel.XDDFSolidFillProperties;
import org.apache.poi.xddf.usermodel.chart.AxisCrossBetween;
import org.apache.poi.xddf.usermodel.chart.AxisCrosses;
import org.apache.poi.xddf.usermodel.chart.AxisOrientation;
import org.apache.poi.xddf.usermodel.chart.AxisPosition;
import org.apache.poi.xddf.usermodel.chart.BarDirection;
import org.apache.poi.xddf.usermodel.chart.BarGrouping;
import org.apache.poi.xddf.usermodel.chart.ChartTypes;
import org.apache.poi.xddf.usermodel.chart.LegendPosition;
import org.apache.poi.xddf.usermodel.chart.XDDFBarChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFCategoryAxis;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory;
import org.apache.poi.xddf.usermodel.chart.XDDFValueAxis;
import org.apache.poi.xssf.usermodel.XSSFChart;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFSheet;

/**
 * A bar chart over rows {@code firstRow} to {@code lastRow} (from 0) of its own sheet; the names of the bars are in column A.
 *
 * @param lying   horizontal bars (long names), else standing ones (months)
 * @param stacked the series on top of each other, else side by side
 * @param max     the highest bar when the bars are counts, 0 = not known: a low count needs whole steps on the axis, else it reads 0, 1, 1, 2, 2
 */
public record XlsxChart(String title, boolean lying, boolean stacked, boolean percent, int firstRow, int lastRow, List<Series> series, long max) {

    public static final String BLUE = "0068EB";
    public static final String GREEN = "2EC27E";
    public static final String ORANGE = "FF9F1C";
    public static final String PINK = "FF8A80";
    /** The order of the course colours; checked for colour-blind readers (doc 24 section 4a). */
    public static final List<String> COURSE_COLOURS = List.of(BLUE, GREEN, ORANGE, "7A3FC4", "E0567A");
    /** "The other courses" together. */
    public static final String REST = "9AA5B8";

    /** One set of bars: its name in the legend, the column with its numbers and its colour. */
    public record Series(String name, int col, String colour) {
    }

    /** Draws the chart from cell ({@code row1}, {@code col1}) to ({@code row2}, {@code col2}). */
    void draw(XSSFSheet sheet, int col1, int row1, int col2, int row2) {
        XSSFChart chart = sheet.createDrawingPatriarch().createChart(new XSSFClientAnchor(col1 > 0 ? 250_000 : 0, 0, 0, 0, col1, row1, col2, row2));
        chart.setTitleText(title);
        chart.setTitleOverlay(false);
        chart.getCTChartSpace().addNewRoundedCorners().setVal(false);
        XDDFCategoryAxis names = chart.createCategoryAxis(lying ? AxisPosition.LEFT : AxisPosition.BOTTOM);
        XDDFValueAxis values = chart.createValueAxis(lying ? AxisPosition.BOTTOM : AxisPosition.LEFT);
        values.setCrosses(lying ? AxisCrosses.MAX : AxisCrosses.AUTO_ZERO);
        values.setMinimum(0);
        values.setCrossBetween(AxisCrossBetween.BETWEEN); // else the first and the last bar are cut in half
        values.setNumberFormat(percent ? "0%" : "#,##0");
        if (max > 0 && max <= 10) {
            values.setMajorUnit(1);
        }
        values.getOrAddMajorGridProperties().setLineProperties(new XDDFLineProperties(solid(XlsxStyles.LINE)));
        if (lying) {
            names.setOrientation(AxisOrientation.MAX_MIN); // the first row on top
        }
        XDDFBarChartData data = (XDDFBarChartData) chart.createData(ChartTypes.BAR, names, values);
        data.setBarDirection(lying ? BarDirection.BAR : BarDirection.COL);
        data.setGapWidth(60);
        if (stacked) {
            data.setBarGrouping(BarGrouping.STACKED);
        }
        var categories = XDDFDataSourcesFactory.fromStringCellRange(sheet, new CellRangeAddress(firstRow, lastRow, 0, 0));
        for (Series s : series) {
            var bars = data.addSeries(categories, XDDFDataSourcesFactory.fromNumericCellRange(sheet, new CellRangeAddress(firstRow, lastRow, s.col(), s.col())));
            bars.setTitle(s.name(), null);
            ((XDDFBarChartData.Series) bars).setFillProperties(solid(s.colour()));
        }
        data.setVaryColors(false);
        chart.plot(data);
        if (stacked) {
            // setOverlap needs a class that poi-ooxml-lite leaves out, so the attribute is set directly.
            var bar = chart.getCTChart().getPlotArea().getBarChartArray(0);
            try (var cursor = (bar.isSetOverlap() ? bar.getOverlap() : bar.addNewOverlap()).newCursor()) {
                cursor.setAttributeText(new QName("val"), "100");
            }
        }
        if (series.size() > 1) {
            chart.getOrAddLegend().setPosition(LegendPosition.BOTTOM);
            chart.getOrAddLegend().setOverlay(false);
        }
    }

    /** Bars inside the cells of a percent column, from 0% to 100%. */
    static void dataBars(XSSFSheet sheet, int firstRow, int lastRow, int col) {
        if (lastRow < firstRow) {
            return;
        }
        var formats = sheet.getSheetConditionalFormatting();
        var rule = formats.createConditionalFormattingRule(XlsxStyles.color(XlsxStyles.BAR));
        var bars = rule.getDataBarFormatting();
        bars.setWidthMin(0); // else 0% shows a short bar
        bars.setWidthMax(100);
        bars.getMinThreshold().setRangeType(ConditionalFormattingThreshold.RangeType.NUMBER);
        bars.getMinThreshold().setValue(0d);
        bars.getMaxThreshold().setRangeType(ConditionalFormattingThreshold.RangeType.NUMBER);
        bars.getMaxThreshold().setValue(1d);
        formats.addConditionalFormatting(new CellRangeAddress[]{new CellRangeAddress(firstRow, lastRow, col, col)}, rule);
    }

    private static XDDFSolidFillProperties solid(String hex) {
        return new XDDFSolidFillProperties(XDDFColor.from(XlsxStyles.rgb(hex)));
    }
}
