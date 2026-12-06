package co.yixiang.yshop.module.infra.framework.excel;

import cn.hutool.extra.spring.SpringUtil;
import co.yixiang.yshop.framework.excel.core.util.ExcelUtils;
import com.alibaba.excel.annotation.ExcelProperty;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.zip.ZipInputStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Pure synthetic workbook bytes; no filesystem input, network, users or database. */
class ExcelDependencyCompatibilityTest {
    @Test
    void projectWriterAndReaderKeepChineseLongPrecisionAndAmounts() throws Exception {
        // Only satisfy SelectSheetWriteHandler's registry lookup; execute the real handlers and POI pipeline.
        var beanFactory = mock(ConfigurableListableBeanFactory.class);
        when(beanFactory.getBeansOfType(any(Class.class))).thenReturn(Collections.emptyMap());
        var response = new MockHttpServletResponse();
        var input = new Entry();
        input.setId(Long.MAX_VALUE); input.setName("合成河岸"); input.setAmount(new BigDecimal("19.90"));
        try (var spring = mockStatic(SpringUtil.class)) {
            spring.when(SpringUtil::getBeanFactory).thenReturn(beanFactory);
            ExcelUtils.write(response, "合成.xlsx", "菜单", Entry.class, List.of(input));
        }
        byte[] bytes = response.getContentAsByteArray();
        assertTrue(bytes.length > 1000);
        assertTrue(response.getHeader("Content-Disposition").startsWith("attachment;filename="));
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var cell = workbook.getSheet("菜单").getRow(1).getCell(0);
            assertEquals(CellType.STRING, cell.getCellType());
            assertEquals(Long.toString(Long.MAX_VALUE), cell.getStringCellValue());
        }
        assertRow(ExcelUtils.read(new MockMultipartFile("file", "合成.xlsx", "application/octet-stream", bytes), Entry.class));
    }

    @Test
    void projectReaderAcceptsWorkbookProducedByOldPoi412() throws Exception {
        assertRow(ExcelUtils.read(new MockMultipartFile("file", "legacy.xlsx", "application/octet-stream", legacy()), Entry.class));
    }

    @Test
    void duplicateWorksheetZipEntryIsRejectedAtOoxmlBoundary() throws Exception {
        byte[] baseline = legacy();
        try (var normal = OPCPackage.open(new ByteArrayInputStream(baseline))) {
            assertFalse(normal.getParts().isEmpty());
        }
        var output = new ByteArrayOutputStream();
        String duplicate = "xl/worksheets/sheet1.xml";
        byte[] original = null;
        try (var zip = new ZipArchiveOutputStream(output);
             var input = new ZipInputStream(new ByteArrayInputStream(baseline))) {
            java.util.zip.ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                byte[] bytes = input.readAllBytes();
                zip.putArchiveEntry(new ZipArchiveEntry(entry.getName())); zip.write(bytes); zip.closeArchiveEntry();
                if (entry.getName().equals(duplicate)) original = bytes;
            }
            assertNotNull(original);
            // Differing duplicate bytes, bounded to this tiny synthetic archive; no external relations.
            byte[] changed = new String(original, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("9223372036854775807", "9223372036854775806")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            // POI stores this identifier in sharedStrings, so append an XML comment to ensure a byte difference.
            if (Arrays.equals(changed, original)) {
                changed = (new String(original, java.nio.charset.StandardCharsets.UTF_8) + "<!-- synthetic duplicate -->")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            assertFalse(Arrays.equals(changed, original));
            zip.putArchiveEntry(new ZipArchiveEntry(duplicate)); zip.write(changed); zip.closeArchiveEntry();
        }
        Exception rejected = assertThrows(Exception.class, () -> {
            try (var ignored = OPCPackage.open(new ByteArrayInputStream(output.toByteArray()))) { ignored.getParts(); }
        });
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = rejected; cause != null; cause = cause.getCause()) messages.append(cause.getMessage()).append(' ');
        assertTrue(messages.toString().toLowerCase(Locale.ROOT)
                .contains("more than 1 entry with the name " + duplicate), messages.toString());
    }

    private static byte[] legacy() throws IOException {
        try (var input = ExcelDependencyCompatibilityTest.class.getResourceAsStream("/excel/legacy-poi412-synthetic.xlsx")) {
            assertNotNull(input); return input.readAllBytes();
        }
    }

    private static void assertRow(List<Entry> rows) {
        assertEquals(1, rows.size()); Entry row = rows.get(0);
        assertEquals(Long.MAX_VALUE, row.getId()); assertEquals("合成河岸", row.getName());
        assertEquals(0, new BigDecimal("19.90").compareTo(row.getAmount()));
    }

    public static class Entry {
        @ExcelProperty(value = "编号", index = 0) private Long id;
        @ExcelProperty(value = "名称", index = 1) private String name;
        @ExcelProperty(value = "金额", index = 2) private BigDecimal amount;
        public Entry() {}
        public Long getId() { return id; } public void setId(Long value) { id = value; }
        public String getName() { return name; } public void setName(String value) { name = value; }
        public BigDecimal getAmount() { return amount; } public void setAmount(BigDecimal value) { amount = value; }
    }
}
