package configgen.write;

import configgen.write.RecordBlock.RecordBlockTransformed;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.FileOutputStream;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ExcelTableFileTest {

    @TempDir
    Path tempDir;

    @Test
    void testReadWrite() throws Exception {
        Path excelPath = tempDir.resolve("test.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("ID");
            row0.createCell(1).setCellValue("名字");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("id");
            row1.createCell(1).setCellValue("name");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("1");
            row2.createCell(1).setCellValue("A");

            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2);

        // Empty row 2
        tableFile.emptyRows(2, 1, null);
        tableFile.saveAndClose();

        // Verify
        try (Workbook wb = new XSSFWorkbook(excelPath.toFile())) {
            Sheet sheet = wb.getSheet("Sheet1");
            Row row2 = sheet.getRow(2);

            if (row2 != null) {
                // Check if cells are blank
                Cell c0 = row2.getCell(0);
                if (c0 != null) {
                    assertEquals(CellType.BLANK, c0.getCellType());
                }
                Cell c1 = row2.getCell(1);
                if (c1 != null) {
                    assertEquals(CellType.BLANK, c1.getCellType());
                }
            }
        }
    }

    @Test
    void testInsertRecordBlock() throws Exception {
        Path excelPath = tempDir.resolve("insert.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("ID");
            row0.createCell(1).setCellValue("名字");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("id");
            row1.createCell(1).setCellValue("name");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("1");
            row2.createCell(1).setCellValue("A");

            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2);

        RecordBlock block = new RecordBlock(2);
        block.setCell(0, 0, "2");
        block.setCell(0, 1, "B");
        RecordBlockTransformed transformed = new RecordBlockTransformed(block, List.of(0, 1));

        tableFile.insertRecordBlock(-1, 0, transformed);
        tableFile.saveAndClose();

        try (Workbook wb = new XSSFWorkbook(excelPath.toFile())) {
            Sheet sheet = wb.getSheet("Sheet1");
            Row row3 = sheet.getRow(3);
            assertNotNull(row3);
            assertEquals("2", row3.getCell(0).getStringCellValue());
            assertEquals("B", row3.getCell(1).getStringCellValue());
        }
    }

    @Test
    void appendKeepsFormulaEvenWhenItDisplaysEmptyText() throws Exception {
        Path excelPath = tempDir.resolve("formula.xlsx");
        try (Workbook wb = new XSSFWorkbook();
             var output = new FileOutputStream(excelPath.toFile())) {
            Sheet sheet = wb.createSheet("Sheet1");
            sheet.createRow(2).createCell(1).setCellFormula("\"\"");
            sheet.createRow(3).createCell(0).setCellValue("");
            sheet.createRow(4).setHeightInPoints(24);
            wb.write(output);
        }

        try (var file = new ExcelTableFile(excelPath, "Sheet1", 2)) {
            assertEquals(3, file.appendLineNum());
        }
    }

    @Test
    void testInsertWithShift() throws Exception {
        Path excelPath = tempDir.resolve("shift.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("ID");
            row0.createCell(1).setCellValue("名字");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("id");
            row1.createCell(1).setCellValue("name");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("1");
            row2.createCell(1).setCellValue("A");

            Row row3 = sheet.createRow(3);
            row3.createCell(0).setCellValue("3");
            row3.createCell(1).setCellValue("C");

            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2);

        RecordBlock block = new RecordBlock(2);
        block.setCell(0, 0, "2");
        block.setCell(0, 1, "B");
        RecordBlockTransformed transformed = new RecordBlockTransformed(block, List.of(0, 1));

        // Insert at row 3 (between 1,A and 3,C)
        tableFile.insertRecordBlock(3, 0, transformed);
        tableFile.saveAndClose();

        try (Workbook wb = new XSSFWorkbook(excelPath.toFile())) {
            Sheet sheet = wb.getSheet("Sheet1");

            // Row 2: 1, A
            Row row2 = sheet.getRow(2);
            assertEquals("1", row2.getCell(0).getStringCellValue());
            assertEquals("A", row2.getCell(1).getStringCellValue());

            // Row 3: 2, B (Inserted)
            Row row3 = sheet.getRow(3);
            assertEquals("2", row3.getCell(0).getStringCellValue());
            assertEquals("B", row3.getCell(1).getStringCellValue());

            // Row 4: 3, C (Shifted)
            Row row4 = sheet.getRow(4);
            assertEquals("3", row4.getCell(0).getStringCellValue());
            assertEquals("C", row4.getCell(1).getStringCellValue());
        }
    }

    @Test
    void testInsertMultipleRowsWithShift() throws Exception {
        Path excelPath = tempDir.resolve("shift_multi.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("ID");
            row0.createCell(1).setCellValue("名字");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("id");
            row1.createCell(1).setCellValue("name");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("1");
            row2.createCell(1).setCellValue("A");

            Row row3 = sheet.createRow(3);
            row3.createCell(0).setCellValue("4");
            row3.createCell(1).setCellValue("D");

            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2);

        RecordBlock block = new RecordBlock(2);
        block.setCell(0, 0, "2");
        block.setCell(0, 1, "B");
        block.setCell(1, 0, "3");
        block.setCell(1, 1, "C");
        RecordBlockTransformed transformed = new RecordBlockTransformed(block, List.of(0, 1));

        // Insert at row 3 (between 1,A and 4,D)
        tableFile.insertRecordBlock(3, 0, transformed);
        tableFile.saveAndClose();

        try (Workbook wb = new XSSFWorkbook(excelPath.toFile())) {
            Sheet sheet = wb.getSheet("Sheet1");

            // Row 2: 1, A
            Row row2 = sheet.getRow(2);
            assertEquals("1", row2.getCell(0).getStringCellValue());
            assertEquals("A", row2.getCell(1).getStringCellValue());

            // Row 3: 2, B (Inserted)
            Row row3 = sheet.getRow(3);
            assertEquals("2", row3.getCell(0).getStringCellValue());
            assertEquals("B", row3.getCell(1).getStringCellValue());

            // Row 4: 3, C (Inserted)
            Row row4 = sheet.getRow(4);
            assertEquals("3", row4.getCell(0).getStringCellValue());
            assertEquals("C", row4.getCell(1).getStringCellValue());

            // Row 5: 4, D (Shifted)
            Row row5 = sheet.getRow(5);
            assertEquals("4", row5.getCell(0).getStringCellValue());
            assertEquals("D", row5.getCell(1).getStringCellValue());
        }
    }

    @Test
    void testEmptyRowsAndKeepCommentCell() throws Exception {
        Path excelPath = tempDir.resolve("test_comment.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            row0.createCell(0).setCellValue("ID");
            row0.createCell(1).setCellValue("注释");
            row0.createCell(2).setCellValue("名字");

            Row row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("id");
            // row1 cell(1) is empty (comment header)
            row1.createCell(2).setCellValue("name");

            Row row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("1");
            row2.createCell(1).setCellValue("注释1");
            row2.createCell(2).setCellValue("A");

            Row row3 = sheet.createRow(3);
            row3.createCell(0).setCellValue("2");
            row3.createCell(1).setCellValue("注释2");
            row3.createCell(2).setCellValue("B");

            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2);

        // Test emptyRows with fieldIndices - 清空第3行（从0开始），即清空数据行"2,注释2,B"，但只清空第0列（id）和第2列（名字），保留注释列（索引1）
        tableFile.emptyRows(3, 1, List.of(0, 2));
        tableFile.saveAndClose();

        // Verify
        try (Workbook wb = new XSSFWorkbook(excelPath.toFile())) {
            Sheet sheet = wb.getSheet("Sheet1");
            Row row3 = sheet.getRow(3);

            if (row3 != null) {
                // 检查第0列（id）应该为空
                Cell c0 = row3.getCell(0);
                if (c0 != null) {
                    assertEquals(CellType.BLANK, c0.getCellType());
                }

                // 检查第1列（注释）应该保持不变
                Cell c1 = row3.getCell(1);
                assertNotNull(c1);
                assertEquals("注释2", c1.getStringCellValue());

                // 检查第2列（名字）应该为空
                Cell c2 = row3.getCell(2);
                if (c2 != null) {
                    assertEquals(CellType.BLANK, c2.getCellType());
                }
            }

            // 其他行应该保持不变
            Row row2 = sheet.getRow(2);
            assertEquals("1", row2.getCell(0).getStringCellValue());
            assertEquals("注释1", row2.getCell(1).getStringCellValue());
            assertEquals("A", row2.getCell(2).getStringCellValue());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testWriteTypedCellBoundaries(boolean xlsx) throws Exception {
        Path excelPath = tempDir.resolve(xlsx ? "typed.xlsx" : "typed.xls");
        try (Workbook wb = WorkbookFactory.create(xlsx)) {
            Sheet sheet = wb.createSheet("Sheet1");
            Row row0 = sheet.createRow(0);
            Row row1 = sheet.createRow(1);
            for (int i = 0; i < 12; i++) {
                row0.createCell(i).setCellValue("H" + i);
                row1.createCell(i).setCellValue("f" + i);
            }
            try (FileOutputStream fos = new FileOutputStream(excelPath.toFile())) {
                wb.write(fos);
            }
        }

        RecordBlock block = new RecordBlock(12);
        block.setCell(0, 0, Integer.MIN_VALUE);
        block.setCell(0, 1, Integer.MAX_VALUE);
        block.setCell(0, 2, -9_999_999_999L);
        block.setCell(0, 3, 9_999_999_999L);
        block.setCell(0, 4, -10_000_000_000L);
        block.setCell(0, 5, 10_000_000_000L);
        block.setCell(0, 6, Long.MIN_VALUE);
        block.setCell(0, 7, 0.1f, "0.1");
        block.setCell(0, 8, -0.0f, "-0.0");
        block.setCell(0, 9, 0.0f, "");
        block.setCell(0, 10, Float.NaN, "NaN");
        block.setCell(0, 11, true);

        try (ExcelTableFile tableFile = new ExcelTableFile(excelPath, "Sheet1", 2)) {
            tableFile.insertRecordBlock(-1, 0, new RecordBlockTransformed(block, List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)));
            tableFile.saveAndClose();
        }

        try (Workbook wb = WorkbookFactory.create(excelPath.toFile(), null, true)) {
            Row row2 = wb.getSheet("Sheet1").getRow(2);
            assertEquals(CellType.NUMERIC, row2.getCell(0).getCellType());
            assertEquals((double) Integer.MIN_VALUE, row2.getCell(0).getNumericCellValue());
            assertEquals(CellType.NUMERIC, row2.getCell(1).getCellType());
            assertEquals((double) Integer.MAX_VALUE, row2.getCell(1).getNumericCellValue());
            assertEquals(CellType.NUMERIC, row2.getCell(2).getCellType());
            assertEquals(-9_999_999_999.0, row2.getCell(2).getNumericCellValue());
            assertEquals(CellType.NUMERIC, row2.getCell(3).getCellType());
            assertEquals(9_999_999_999.0, row2.getCell(3).getNumericCellValue());
            if (xlsx) {
                assertEquals(Integer.toString(Integer.MIN_VALUE), ((XSSFCell) row2.getCell(0)).getCTCell().getV());
                assertEquals(Integer.toString(Integer.MAX_VALUE), ((XSSFCell) row2.getCell(1)).getCTCell().getV());
                assertEquals("-9999999999", ((XSSFCell) row2.getCell(2)).getCTCell().getV());
                assertEquals("9999999999", ((XSSFCell) row2.getCell(3)).getCTCell().getV());
            }

            assertEquals(CellType.STRING, row2.getCell(4).getCellType());
            assertEquals("-10000000000", row2.getCell(4).getStringCellValue());
            assertEquals(CellType.STRING, row2.getCell(5).getCellType());
            assertEquals("10000000000", row2.getCell(5).getStringCellValue());
            assertEquals(CellType.STRING, row2.getCell(6).getCellType());
            assertEquals(Long.toString(Long.MIN_VALUE), row2.getCell(6).getStringCellValue());

            assertEquals(CellType.NUMERIC, row2.getCell(7).getCellType());
            assertEquals(0.1, row2.getCell(7).getNumericCellValue());
            assertEquals(CellType.NUMERIC, row2.getCell(8).getCellType());
            assertEquals(0.0, row2.getCell(8).getNumericCellValue());
            assertEquals(CellType.STRING, row2.getCell(9).getCellType());
            assertEquals("", row2.getCell(9).getStringCellValue());
            assertEquals(CellType.STRING, row2.getCell(10).getCellType());
            assertEquals("NaN", row2.getCell(10).getStringCellValue());

            assertEquals(CellType.BOOLEAN, row2.getCell(11).getCellType());
            assertTrue(row2.getCell(11).getBooleanCellValue());
        }
    }
}
