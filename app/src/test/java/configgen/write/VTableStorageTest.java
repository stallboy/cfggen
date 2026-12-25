package configgen.write;

import com.alibaba.fastjson2.JSONObject;
import configgen.Resources;
import configgen.ctx.Context;
import configgen.data.CfgData.DTable;
import configgen.util.Logger;
import configgen.util.CSVUtil;
import configgen.value.CfgValue;
import configgen.value.ValueUtil;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static java.util.Objects.requireNonNull;
import static configgen.value.CfgValue.VList;
import static configgen.value.CfgValue.VStruct;
import static configgen.value.CfgValue.VTable;
import static configgen.value.CfgValue.Value;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 addOrUpdateRecord 对嵌套 block 表的幂等性：同一份 record 反复写回 + reload，
 * wave/spawn 数不漂移、文件无残留行。
 *
 * <p>复现 levelmonster 的"点更新多出节点"：根因是清空行数算少了（VTableStorage.findRecordLoc
 * 用 mapToBlock 的逻辑行数，不含人工空分隔行），残留的旧行在 reload 时被当成新元素。
 */
class VTableStorageTest {
    private @TempDir Path tempDir;

    @BeforeAll
    static void setupLogger() {
        Logger.setPrinter(Logger.Printer.nullPrinter);
    }

    @AfterAll
    static void setDefaultLogger() {
        Logger.setPrinter(Logger.Printer.outPrinter);
    }

    @Test
    void deletingRecordPreservesUnmappedColumn() throws IOException {
        Resources.addTempFileFromText("config.cfg", tempDir, "table t[id] { id:int; }");
        Path source = tempDir.resolve("t.csv");
        Files.writeString(source, "ignored,ID\n,id\ncomment,1\nkeep,2\n");
        Context context = Context.load(tempDir);

        var result = DeleteService.deleteRecord(context, context.makeValue(), "t", "1");

        assertEquals(DeleteService.DeleteErrorCode.OK, result.errorCode());
        assertEquals(List.of("comment", ""), CSVUtil.read(source).get(2).getFields());
        assertEquals(List.of("keep", "2"), CSVUtil.read(source).get(3).getFields());
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void deletingExcelBlockPreservesUnmappedCellsOnEveryLine(boolean xlsx, boolean columnMode) throws IOException {
        String metadata = columnMode ? " (columnMode)" : "";
        Resources.addTempFileFromText("config.cfg", tempDir,
                "table t[id]" + metadata + " { id:int; values:list<int> (block=1); }");
        Path source = tempDir.resolve(xlsx ? "t.xlsx" : "t.xls");
        String[][] data = {
                {"ID", "Notes", "Values"},
                {"id", "", "values"},
                {"1", "first", "10"},
                {"", "continuation", "11"},
                {"2", "next", "20"}
        };
        try (var workbook = WorkbookFactory.create(xlsx);
             var output = Files.newOutputStream(source)) {
            var sheet = workbook.createSheet("t");
            for (int line = 0; line < data.length; line++) {
                for (int field = 0; field < data[line].length; field++) {
                    int row = columnMode ? field : line;
                    int col = columnMode ? line : field;
                    var physicalRow = sheet.getRow(row);
                    if (physicalRow == null) {
                        physicalRow = sheet.createRow(row);
                    }
                    physicalRow.createCell(col).setCellValue(data[line][field]);
                }
            }
            workbook.write(output);
        }

        if (xlsx) {
            Context context = Context.load(tempDir);
            var result = DeleteService.deleteRecord(context, context.makeValue(), "t", "1");
            assertEquals(DeleteService.DeleteErrorCode.OK, result.errorCode());
            assertEquals(1, requireNonNull(Context.load(tempDir).makeValue().getTable("t")).primaryKeyMap().size());
        } else {
            // Context's default FastExcel reader only supports OOXML.
            try (TableFile file = columnMode
                    ? new ColumnModeExcelTableFile(source, "t", 2)
                    : new ExcelTableFile(source, "t", 2)) {
                file.emptyRows(2, 2, List.of(0, 2));
                file.saveAndClose();
            }
        }

        try (var workbook = WorkbookFactory.create(source.toFile(), null, true)) {
            Sheet sheet = workbook.getSheet("t");
            for (int line : List.of(2, 3)) {
                assertEquals(line == 2 ? "first" : "continuation",
                        sheet.getRow(columnMode ? 1 : line).getCell(columnMode ? line : 1).getStringCellValue());
                assertEquals(CellType.BLANK,
                        sheet.getRow(columnMode ? 2 : line).getCell(columnMode ? line : 2).getCellType());
            }
            assertEquals("20", sheet.getRow(columnMode ? 2 : 4).getCell(columnMode ? 4 : 2).getStringCellValue());
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void appendXlsxIgnoresTrailingFormatting(boolean columnMode) throws IOException {
        String metadata = columnMode ? " (columnMode)" : "";
        Resources.addTempFileFromText("config.cfg", tempDir, "table t[id]" + metadata + " { id:int; }");
        Path source = tempDir.resolve("t.xlsx");
        try (var workbook = new XSSFWorkbook();
             var output = Files.newOutputStream(source)) {
            var sheet = workbook.createSheet("t");
            var version = workbook.getSpreadsheetVersion();
            int limit = columnMode ? version.getLastColumnIndex() : version.getLastRowIndex();
            var style = workbook.createCellStyle();
            style.setWrapText(true);
            createIdCell(sheet, columnMode, 0).setCellValue("ID");
            createIdCell(sheet, columnMode, 1).setCellValue("id");
            createIdCell(sheet, columnMode, 84).setCellValue("1");
            createIdCell(sheet, columnMode, 85).setCellStyle(style);
            createIdCell(sheet, columnMode, limit).setCellStyle(style);
            workbook.write(output);
        }

        Context context = Context.load(tempDir);
        var result = AddOrUpdateService.addOrUpdateRecord(context, context.makeValue(), "t", "{\"id\":2}");
        assertEquals(AddOrUpdateService.AddOrUpdateErrorCode.AddOK, result.errorCode());
        assertTrue(result.errorMessages().isEmpty(), result.errorMessages()::toString);
        var reloaded = requireNonNull(requireNonNull(result.newCfgValue()).getTable("t"));
        assertEquals(List.of("1", "2"), reloaded.primaryKeyMap().keySet().stream().map(Value::packStr).sorted().toList());
        try (var workbook = WorkbookFactory.create(source.toFile(), null, true)) {
            Sheet sheet = workbook.getSheet("t");
            assertEquals("1", cellAt(sheet, columnMode, 84, 0).getStringCellValue());
            var added = cellAt(sheet, columnMode, 85, 0);
            assertEquals(2, added.getNumericCellValue());
            assertTrue(added.getCellStyle().getWrapText());
        }
    }

    private static org.apache.poi.ss.usermodel.Cell createIdCell(Sheet sheet, boolean columnMode, int line) {
        return CellUtil.getRow(columnMode ? 0 : line, sheet).createCell(columnMode ? line : 0);
    }

    @Test
    void failedExcelEditClosesWorkbookWithoutChangingFile() throws IOException {
        Path source = tempDir.resolve("t.xlsx");
        try (var workbook = new XSSFWorkbook();
             var output = Files.newOutputStream(source)) {
            workbook.createSheet("t").createRow(2).createCell(0).setCellValue("old");
            workbook.write(output);
        }
        byte[] original = Files.readAllBytes(source);

        var file = new ExcelTableFile(source, "t", 2);
        var workbookPackage = ((XSSFWorkbook) file.workbook).getPackage();
        assertThrows(IllegalArgumentException.class, () -> {
            try (file) {
                file.emptyRows(2, 1, null);
                RecordBlock block = new RecordBlock(1);
                block.setCell(0, 0, "x".repeat(32768));
                file.insertRecordBlock(2, 1, new RecordBlock.RecordBlockTransformed(block, List.of(0)));
            }
        });
        assertTrue(workbookPackage.isClosed());
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test
    void sepTextListRoundTripsThroughCsvWriteAndReload() throws IOException {
        Resources.addTempFileFromText("config.cfg", tempDir,
                "table t[id] { id:int; values:list<str> (sep=';'); }");
        Path source = tempDir.resolve("t.csv");
        CSVUtil.writeToFile(source.toFile(), List.of(List.of("ID", "Values"),
                List.of("id", "values"), List.of("1", ";legacy;;")));
        Context context = Context.load(tempDir);
        CfgValue initial = context.makeValue();
        assertEquals(List.of("legacy"), firstStringList(initial));

        List<String> expected = List.of("", "a;b", "a\"b", "a\rb", "");
        String json = JSONObject.of("id", 1, "values", expected).toJSONString();
        var result = AddOrUpdateService.addOrUpdateRecord(context, initial, "t", json);

        assertEquals(AddOrUpdateService.AddOrUpdateErrorCode.UpdateOK, result.errorCode());
        assertEquals(expected,
                firstStringList(Context.load(tempDir).makeValue()));
    }

    private static List<String> firstStringList(CfgValue value) {
        var record = requireNonNull(value.getTable("t")).primaryKeyMap().values().iterator().next();
        return ((VList) record.values().get(1)).valueList().stream()
                .map(item -> ((CfgValue.VString) item).value()).toList();
    }

    @Test
    void addOrUpdateRecord_idempotentWithNestedBlockAndManualSeparator() throws IOException {
        String cfgStr = """
                struct LevelWave {
                    waveIndex:int;
                    startTime:float;
                    spawns:list<LevelSpawn> (block=1);
                }
                struct LevelSpawn {
                    pathId:int;
                    monsterId:int;
                }
                table t[id] {
                    id:int;
                    waves:list<LevelWave> (block=1);
                }
                """;
        Resources.addTempFileFromText("config.cfg", tempDir, cfgStr);

        // 列: id, waveIndex, startTime, 〔空分隔列〕, pathId, monsterId
        // 关键: 两个 wave 之间放一行全空人工分隔行（模拟 levelmonster 的视觉分组空白，
        // 它会被 CellParser 从内存表过滤，但物理行仍在文件里，使物理行跨度 > 逻辑元素行数）
        String csvStr = """
                关卡ID,波次,启动时间,总时间,路径,怪物ID
                id,waves,startTime,,pathId,monsterId
                1,1,0.0,1,1001,2001
                ,,1.0,1,1002,2002
                ,,1.0,1,1003,2003
                ,,,,,
                ,2,2.0,1,1004,2004
                ,,2.0,1,1005,2005
                """;
        Resources.addTempFileFromText("t.csv", tempDir, csvStr);

        Context ctx = Context.load(tempDir);
        CfgValue cfgValue = ctx.makeValue();
        VTable vTable = requireNonNull(cfgValue.getTable("t"));
        DTable dTable = requireNonNull(ctx.cfgData().getDTable("t"));

        int expectedWaves = 2;
        int[] expectedSpawns = {3, 2};

        VStruct record = vTable.primaryKeyMap().values().iterator().next();
        Value pk = ValueUtil.extractPrimaryKeyValue(record, vTable.schema());

        for (int round = 0; round < 3; round++) {
            // 把当前 record 原样写回（模拟“没改数据点更新”）
            VTableStorage.addOrUpdateRecord(ctx, vTable, dTable, pk, record);

            ValueUpdater.NewCfgValueResult nr = ValueUpdater.updateByReloadTableData(ctx, cfgValue, vTable);
            ctx.updateDataAndValue(nr.newCfgData(), nr.newCfgValue());
            cfgValue = nr.newCfgValue();
            vTable = requireNonNull(cfgValue.getTable("t"));
            dTable = requireNonNull(ctx.cfgData().getDTable("t"));
            record = requireNonNull(vTable.primaryKeyMap().get(pk));

            VList waves = (VList) record.values().get(1);
            assertEquals(expectedWaves, waves.valueList().size(),
                    "round " + round + " wave count drift");
            for (int i = 0; i < expectedWaves; i++) {
                VList spawns = (VList) ((VStruct) waves.valueList().get(i)).values().get(2);
                assertEquals(expectedSpawns[i], spawns.valueList().size(),
                        "round " + round + " wave " + (i + 1) + " spawn count drift");
            }
        }

        // 文件物理行无残留：block=1 下每个 spawn 占一行（wave header 行含 spawn1），
        // 故非空数据行数应 == spawn 总数；若清空行数算少了，残留旧行会使该数变大。
        var rows = CSVUtil.read(tempDir.resolve("t.csv"));
        long nonEmptyDataLines = rows.stream()
                .skip(2)
                .filter(row -> List.of(0, 1, 2, 4, 5).stream().anyMatch(i -> !row.getField(i).isEmpty()))
                .count();
        assertEquals(5, rows.stream().skip(2).filter(row -> row.getField(3).equals("1")).count());
        long expected = Arrays.stream(expectedSpawns).sum();
        assertEquals(expected, nonEmptyDataLines, "physical data line count (residue check)");
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void addOrUpdateXlsxWritesTypedCellsBySchema(boolean columnMode) throws IOException {
        String metadata = columnMode ? " (columnMode)" : "";
        String cfgStr = """
                struct Sub {
                    count:int;
                    enabled:bool;
                }
                table t[id]%s {
                    id:int;
                    flag:bool;
                    smallLong:long;
                    bigLong:long;
                    ratio:float;
                    code:str;
                    sub:Sub;
                    nums:list<int> (block=1);
                    sepNums:list<int> (sep=',');
                }
                """.formatted(metadata);
        Resources.addTempFileFromText("config.cfg", tempDir, cfgStr);

        Path source = tempDir.resolve("t.xlsx");
        String[][] initialData = {
                {"ID", "开关", "短长整", "大长整", "比例", "文本编码", "子数量", "子开关", "数组", "分隔数组"},
                {"id", "flag", "smallLong", "bigLong", "ratio", "code", "sub.count", "sub.enabled", "nums", "sepNums"},
                {"1", "false", "10", "100", "0.5", "001", "2", "false", "10", "1,2"}
        };
        try (var workbook = new XSSFWorkbook();
             var output = Files.newOutputStream(source)) {
            var sheet = workbook.createSheet("t");
            for (int line = 0; line < initialData.length; line++) {
                for (int field = 0; field < initialData[line].length; field++) {
                    int row = columnMode ? field : line;
                    int col = columnMode ? line : field;
                    var physicalRow = sheet.getRow(row);
                    if (physicalRow == null) {
                        physicalRow = sheet.createRow(row);
                    }
                    physicalRow.createCell(col).setCellValue(initialData[line][field]);
                }
            }
            workbook.write(output);
        }

        Context ctx = Context.load(tempDir);
        CfgValue initial = ctx.makeValue();

        // 更新已有记录（原本全为字符串 cell），并新增一条包含大整数/边界整数的记录
        String updateJson = """
                {
                    "id": 1,
                    "flag": true,
                    "smallLong": 9999999999,
                    "bigLong": 1234567890123456789,
                    "ratio": 0.1,
                    "code": "123",
                    "sub": {"count": -2147483648, "enabled": true},
                    "nums": [10000001, 2147483647],
                    "sepNums": [3, 4]
                }
                """;
        var updateRes = AddOrUpdateService.addOrUpdateRecord(ctx, initial, "t", updateJson);
        assertEquals(AddOrUpdateService.AddOrUpdateErrorCode.UpdateOK, updateRes.errorCode());
        assertTrue(updateRes.errorMessages().isEmpty(), () -> "unexpected errors: " + updateRes.errorMessages());

        String addJson = """
                {
                    "id": 10000002,
                    "flag": false,
                    "smallLong": -123,
                    "bigLong": 10000000000,
                    "ratio": 0.0001,
                    "code": "true",
                    "sub": {"count": 0, "enabled": false},
                    "nums": [5],
                    "sepNums": [6]
                }
                """;
        var addRes = AddOrUpdateService.addOrUpdateRecord(ctx, requireNonNull(updateRes.newCfgValue()), "t", addJson);
        assertEquals(AddOrUpdateService.AddOrUpdateErrorCode.AddOK, addRes.errorCode());
        assertTrue(addRes.errorMessages().isEmpty(), () -> "unexpected errors: " + addRes.errorMessages());

        // 用 POI 直接检查单元格物理类型与值
        try (var input = Files.newInputStream(source);
             var workbook = new XSSFWorkbook(input)) {
            Sheet sheet = workbook.getSheet("t");
            int line1 = 2; // id=1 首行
            int line2 = 3; // nums[1] 续行
            int line3 = 4; // id=10000002 行

            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line1, 0).getCellType());
            assertEquals(1.0, cellAt(sheet, columnMode, line1, 0).getNumericCellValue());
            assertEquals("1", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line1, 0)).getCTCell().getV());

            assertEquals(CellType.BOOLEAN, cellAt(sheet, columnMode, line1, 1).getCellType());
            assertTrue(cellAt(sheet, columnMode, line1, 1).getBooleanCellValue());

            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line1, 2).getCellType());
            assertEquals(9999999999.0, cellAt(sheet, columnMode, line1, 2).getNumericCellValue());
            assertEquals("9999999999", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line1, 2)).getCTCell().getV());

            assertEquals(CellType.STRING, cellAt(sheet, columnMode, line1, 3).getCellType());
            assertEquals("1234567890123456789", cellAt(sheet, columnMode, line1, 3).getStringCellValue());

            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line1, 4).getCellType());
            assertEquals(0.1, cellAt(sheet, columnMode, line1, 4).getNumericCellValue());

            // str 字段即使内容看起来像数字，也保持为 STRING
            assertEquals(CellType.STRING, cellAt(sheet, columnMode, line1, 5).getCellType());
            assertEquals("123", cellAt(sheet, columnMode, line1, 5).getStringCellValue());

            // 嵌套 struct 按子字段类型写入
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line1, 6).getCellType());
            assertEquals("-2147483648", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line1, 6)).getCTCell().getV());
            assertEquals(CellType.BOOLEAN, cellAt(sheet, columnMode, line1, 7).getCellType());
            assertTrue(cellAt(sheet, columnMode, line1, 7).getBooleanCellValue());

            // block list 元素按 int 写入 NUMERIC，且无科学计数法
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line1, 8).getCellType());
            assertEquals(10000001.0, cellAt(sheet, columnMode, line1, 8).getNumericCellValue());
            assertEquals("10000001", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line1, 8)).getCTCell().getV());
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line2, 8).getCellType());
            assertEquals("2147483647", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line2, 8)).getCTCell().getV());

            // sep list 保持 STRING
            assertEquals(CellType.STRING, cellAt(sheet, columnMode, line1, 9).getCellType());
            assertEquals("3,4", cellAt(sheet, columnMode, line1, 9).getStringCellValue());

            // 新增行检查
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line3, 0).getCellType());
            assertEquals("10000002", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line3, 0)).getCTCell().getV());
            assertEquals(CellType.BOOLEAN, cellAt(sheet, columnMode, line3, 1).getCellType());
            assertFalse(cellAt(sheet, columnMode, line3, 1).getBooleanCellValue());
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line3, 2).getCellType());
            assertEquals(-123.0, cellAt(sheet, columnMode, line3, 2).getNumericCellValue());
            assertEquals(CellType.STRING, cellAt(sheet, columnMode, line3, 3).getCellType());
            assertEquals("10000000000", cellAt(sheet, columnMode, line3, 3).getStringCellValue());
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line3, 4).getCellType());
            assertEquals(0.0001, cellAt(sheet, columnMode, line3, 4).getNumericCellValue());
            assertEquals(CellType.STRING, cellAt(sheet, columnMode, line3, 5).getCellType());
            assertEquals("true", cellAt(sheet, columnMode, line3, 5).getStringCellValue());
            assertEquals(CellType.NUMERIC, cellAt(sheet, columnMode, line3, 6).getCellType());
            assertEquals("0", ((org.apache.poi.xssf.usermodel.XSSFCell) cellAt(sheet, columnMode, line3, 6)).getCTCell().getV());
            assertEquals(CellType.BOOLEAN, cellAt(sheet, columnMode, line3, 7).getCellType());
            assertFalse(cellAt(sheet, columnMode, line3, 7).getBooleanCellValue());
        }

        // 用 FastExcel 重新完整加载，验证无类型解析报错且所有值准确回读
        CfgValue reloaded = Context.load(tempDir).makeValue();
        VTable reloadedTable = requireNonNull(reloaded.getTable("t"));
        assertEquals(2, reloadedTable.primaryKeyMap().size());

        VStruct r1 = requireNonNull(reloadedTable.primaryKeyMap().get(new CfgValue.VInt(1, configgen.data.Source.DFile.of("t", "t"))));
        assertEquals(new CfgValue.VBool(true, configgen.data.Source.DFile.of("t", "t")), r1.values().get(1));
        assertEquals(9999999999L, ((CfgValue.VLong) r1.values().get(2)).value());
        assertEquals(1234567890123456789L, ((CfgValue.VLong) r1.values().get(3)).value());
        assertEquals(0.1f, ((CfgValue.VFloat) r1.values().get(4)).value());
        assertEquals("123", ((CfgValue.VString) r1.values().get(5)).value());
        VStruct r1Sub = (VStruct) r1.values().get(6);
        assertEquals(Integer.MIN_VALUE, ((CfgValue.VInt) r1Sub.values().get(0)).value());
        assertTrue(((CfgValue.VBool) r1Sub.values().get(1)).value());
        assertEquals(List.of(10000001, Integer.MAX_VALUE), ((VList) r1.values().get(7)).valueList().stream()
                .map(v -> ((CfgValue.VInt) v).value()).toList());

        VStruct r2 = requireNonNull(reloadedTable.primaryKeyMap().get(new CfgValue.VInt(10000002, configgen.data.Source.DFile.of("t", "t"))));
        assertEquals(new CfgValue.VBool(false, configgen.data.Source.DFile.of("t", "t")), r2.values().get(1));
        assertEquals(-123L, ((CfgValue.VLong) r2.values().get(2)).value());
        assertEquals(10000000000L, ((CfgValue.VLong) r2.values().get(3)).value());
        assertEquals(0.0001f, ((CfgValue.VFloat) r2.values().get(4)).value());
        assertEquals("true", ((CfgValue.VString) r2.values().get(5)).value());
        VStruct r2Sub = (VStruct) r2.values().get(6);
        assertEquals(0, ((CfgValue.VInt) r2Sub.values().get(0)).value());
        assertFalse(((CfgValue.VBool) r2Sub.values().get(1)).value());
    }

    private static org.apache.poi.ss.usermodel.Cell cellAt(Sheet sheet, boolean columnMode, int line, int field) {
        int row = columnMode ? field : line;
        int col = columnMode ? line : field;
        return requireNonNull(requireNonNull(sheet.getRow(row)).getCell(col));
    }
}
