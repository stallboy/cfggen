package configgen.write;

import configgen.write.RecordBlock.RecordBlockTransformed;
import org.junit.jupiter.api.Test;

import java.util.List;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

class RecordBlockTest {

    @Test
    void testSetCellAndGetRowCount() {
        RecordBlock block = new RecordBlock(3);
        assertEquals(0, block.getRowCount());

        block.setCell(0, 0, "0-0");
        assertEquals(1, block.getRowCount());

        block.setCell(2, 1, "2-1");
        assertEquals(3, block.getRowCount());
    }

    @Test
    void testExpandIfNeeded() {
        RecordBlock block = new RecordBlock(2);
        // Initial capacity is 4
        block.setCell(5, 0, "5-0");
        assertEquals(6, block.getRowCount());

        // Should expand
        block.setCell(10, 0, "10-0");
        assertEquals(11, block.getRowCount());
    }

    // This test deliberately violates the non-null argument contract.
    @Test
    void testSetCellInvalidArgs() {
        RecordBlock block = new RecordBlock(2);
        assertThrows(IllegalArgumentException.class, () -> block.setCell(-1, 0, "val"));
        assertThrows(IllegalArgumentException.class, () -> block.setCell(0, -1, "val"));
        assertThrows(IllegalArgumentException.class, () -> block.setCell(0, 2, "val"));
        //noinspection DataFlowIssue
        assertThrows(NullPointerException.class, () -> block.setCell(0, 0, null));
    }

    @Test
    void testTransformed() {
        RecordBlock block = new RecordBlock(3);
        block.setCell(0, 0, "A");
        block.setCell(0, 1, "B");
        block.setCell(0, 2, "C");

        // Map 0->0, 1->2, 2->3
        List<Integer> indices = List.of(0, 2, 3);
        RecordBlockTransformed transformed = new RecordBlockTransformed(block, indices);

        assertEquals(1, transformed.getRowCount());
        var row = java.util.Objects.requireNonNull(transformed.getRow(0));

        // Expected: size 4.
        // 0 -> A
        // 1 -> null
        // 2 -> B
        // 3 -> C
        assertEquals(4, requireNonNull(row).length);
        assertEquals("A", row[0]);
        assertNull(row[1]);
        assertEquals("B", row[2]);
        assertEquals("C", row[3]);
    }

    @Test
    void testTransformedInvalidArgs() {
        RecordBlock block = new RecordBlock(2);
        List<Integer> indices = List.of(1);
        assertThrows(IllegalArgumentException.class, () -> new RecordBlockTransformed(block, indices));
    }

    @Test
    void testTypedCells() {
        RecordBlock block = new RecordBlock(7);
        block.setCell(0, 0, true);
        block.setCell(0, 1, 10000001);
        block.setCell(0, 2, 9_999_999_999L);
        block.setCell(0, 3, 10_000_000_000L);
        block.setCell(0, 4, Long.MIN_VALUE);
        block.setCell(0, 5, 0.1f, "0.1");
        block.setCell(0, 6, 0.0f, "");

        RecordBlockTransformed transformed = new RecordBlockTransformed(block, List.of(0, 1, 2, 3, 4, 5, 6));
        var cellRow = requireNonNull(transformed.getCellRow(0));
        assertEquals(new RecordBlock.CellValue.Bool(true), cellRow[0]);
        assertEquals(new RecordBlock.CellValue.IntNum(10000001L), cellRow[1]);
        assertEquals(new RecordBlock.CellValue.IntNum(9_999_999_999L), cellRow[2]);
        assertEquals(new RecordBlock.CellValue.IntNum(10_000_000_000L), cellRow[3]);
        assertEquals(new RecordBlock.CellValue.IntNum(Long.MIN_VALUE), cellRow[4]);
        assertEquals(new RecordBlock.CellValue.FloatNum(0.1f, "0.1"), cellRow[5]);
        assertEquals(new RecordBlock.CellValue.FloatNum(0.0f, ""), cellRow[6]);

        var strRow = requireNonNull(transformed.getRow(0));
        assertArrayEquals(new String[]{"true", "10000001", "9999999999", "10000000000", Long.toString(Long.MIN_VALUE), "0.1", ""}, strRow);
    }
}
