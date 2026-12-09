package configgen.write;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * RecordBlock接口用于表示记录块，提供单元格写入操作
 */
public class RecordBlock {

    public sealed interface CellValue {
        String text();

        record Str(String value) implements CellValue {
            public Str {
                Objects.requireNonNull(value);
            }

            @Override
            public String text() {
                return value;
            }
        }

        record Bool(boolean value) implements CellValue {
            @Override
            public String text() {
                return Boolean.toString(value);
            }
        }

        record IntNum(long value) implements CellValue {
            @Override
            public String text() {
                return Long.toString(value);
            }
        }

        record FloatNum(float value, String text) implements CellValue {
            public FloatNum {
                Objects.requireNonNull(text);
            }
        }
    }

    private final int maxColumns;
    private @Nullable CellValue[] @Nullable [] cells;
    private int maxRow = -1;

    public RecordBlock(int maxColumns) {
        this.maxColumns = maxColumns;
        this.cells = new CellValue[4][];
    }

    /**
     * 设置单元格的字符串值
     * @param row 行号（从0开始）
     * @param col 列号（从0开始）
     * @param value 单元格值
     */
    public void setCell(int row, int col, String value) {
        Objects.requireNonNull(value);
        setCellValue(row, col, new CellValue.Str(value));
    }

    public void setCell(int row, int col, boolean value) {
        setCellValue(row, col, new CellValue.Bool(value));
    }

    public void setCell(int row, int col, int value) {
        setCellValue(row, col, new CellValue.IntNum(value));
    }

    public void setCell(int row, int col, long value) {
        setCellValue(row, col, new CellValue.IntNum(value));
    }

    public void setCell(int row, int col, float value, String text) {
        Objects.requireNonNull(text);
        setCellValue(row, col, new CellValue.FloatNum(value, text));
    }

    public void setCellValue(int row, int col, CellValue value) {
        Objects.requireNonNull(value);
        if (row < 0 || col < 0 || col >= maxColumns) {
            throw new IllegalArgumentException("Invalid row or column index");
        }
        expandIfNeeded(row);
        @Nullable CellValue[] rowCells = cells[row];
        if (rowCells == null) {
            rowCells = new CellValue[maxColumns];
            cells[row] = rowCells;
        }
        rowCells[col] = value;
        if (row > maxRow) {
            maxRow = row;
        }
    }

    private void expandIfNeeded(int row) {
        int neededRows = row + 1;
        int len = cells.length;
        boolean needExpand = false;
        while (len < neededRows) {
            len *= 2;
            needExpand = true;
        }

        if (needExpand) {
            @Nullable CellValue[] @Nullable [] newCells = new CellValue[len][];
            System.arraycopy(cells, 0, newCells, 0, cells.length);
            cells = newCells;
        }
    }

    /**
     * 获取记录块的行数
     * @return 行数
     */
    public int getRowCount() {
        return maxRow + 1;
    }

    public static class RecordBlockTransformed {
        private final RecordBlock block;
        private final List<Integer> fieldIndices;
        private final int dataMaxColumns;

        public RecordBlockTransformed(RecordBlock block, List<Integer> fieldIndices) {
            this.block = block;
            this.fieldIndices = fieldIndices;
            this.dataMaxColumns = fieldIndices.getLast() + 1;
            if (block.maxColumns != fieldIndices.size()) {
                throw new IllegalArgumentException("fieldIndices size does not match block columns");
            }
        }


        public @Nullable String @Nullable [] getRow(int row) {
            return mapRow(row, String[]::new, CellValue::text);
        }

        public @Nullable CellValue @Nullable [] getCellRow(int row) {
            return mapRow(row, CellValue[]::new, Function.identity());
        }

        private <T> @Nullable T @Nullable [] mapRow(int row,
                                                      IntFunction<@Nullable T[]> arrayFactory,
                                                      Function<CellValue, T> mapper) {
            if (row < 0 || row > block.maxRow) {
                throw new IllegalArgumentException("Invalid row index");
            }
            @Nullable CellValue[] rowCells = block.cells[row];
            if (rowCells == null) {
                return null;
            }
            @Nullable T[] trans = arrayFactory.apply(dataMaxColumns);
            for (int i = 0; i < block.maxColumns; i++) {
                CellValue cell = rowCells[i];
                if (cell != null) {
                    int fi = fieldIndices.get(i);
                    trans[fi] = mapper.apply(cell);
                }
            }
            return trans;
        }

        /**
         * 获取记录块的行数
         * @return 行数
         */
        public int getRowCount() {
            return block.getRowCount();
        }


    }

}