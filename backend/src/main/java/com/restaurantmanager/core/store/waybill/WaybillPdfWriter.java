package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillDocument;
import com.restaurantmanager.core.store.waybill.WaybillService.WaybillLine;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;

/**
 * Renders a stock issue waybill as an A4 PDF with the standard Helvetica fonts and, when signed, the recipient's
 * signature image. Long waybills continue on further pages with the table header repeated; the acknowledgement and
 * signature block always closes the last page.
 */
public final class WaybillPdfWriter {
    private static final double W = 595, H = 842, M = 36;
    private static final double ROW = 15;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final String[] HEAD = {"Code", "Item", "Category", "Req.", "Appr.", "Issued", "Unit", "Class", "Return by", "Ret.", "Out."};
    private static final double[] REL = {1.0, 2.4, 1.4, 0.7, 0.7, 0.75, 0.6, 1.05, 1.2, 0.6, 0.6};

    private final WaybillDocument doc;
    private final ZoneId zone;
    private final double[] widths = new double[REL.length];
    private final List<StringBuilder> pages = new ArrayList<>();
    private StringBuilder page;
    private double y;

    private WaybillPdfWriter(WaybillDocument doc, ZoneId zone) {
        this.doc = doc;
        this.zone = zone;
        double total = 0;
        for (double r : REL) total += r;
        for (int i = 0; i < REL.length; i++) widths[i] = (W - 2 * M) * REL[i] / total;
    }

    public static byte[] write(WaybillDocument doc, byte[] signaturePng, ZoneId zone) {
        return new WaybillPdfWriter(doc, zone).render(signaturePng);
    }

    private byte[] render(byte[] signaturePng) {
        Image signature = signaturePng == null ? null : Image.from(signaturePng);
        newPage(true);
        details();
        tableHeader();
        for (WaybillLine line : doc.lines()) {
            if (y - ROW < M + 40) {
                newPage(false);
                tableHeader();
            }
            row(line);
        }
        if (y < M + 300) {
            newPage(false);
        }
        closing(signature != null);
        for (int i = 0; i < pages.size(); i++) {
            text(pages.get(i), "F1", 7, M, 22, "Page " + (i + 1) + " of " + pages.size() + "   |   " + doc.number()
                    + "   |   Generated " + DATE_TIME.format(Instant.now().atZone(zone)) + " by " + doc.product());
        }
        return assemble(signature);
    }

    private void newPage(boolean first) {
        page = new StringBuilder();
        pages.add(page);
        y = H - M;
        // brand band
        page.append(String.format("0.17 0.11 0.08 rg %.1f %.1f %.1f %.1f re f 0 g\n", 0.0, H - 70, W, 70.0));
        text(page, "F2", 8, M, H - 24, "1 1 1", doc.product().toUpperCase());
        text(page, "F2", 18, M, H - 48, "1 1 1", doc.venueName());
        text(page, "F2", 13, W - M - width("STOCK ISSUE WAYBILL", 13, true), H - 30, "1 1 1", "STOCK ISSUE WAYBILL");
        text(page, "F1", 10, W - M - width(doc.number(), 10, false), H - 48, "0.95 0.85 0.6", doc.number());
        y = H - 90;
        String copy = doc.printCount() <= 1 ? "ORIGINAL" : "REPRINT - COPY " + doc.printCount();
        String status = switch (doc.status()) {
            case PENDING_ACKNOWLEDGEMENT -> "AWAITING RECIPIENT SIGNATURE";
            case ACKNOWLEDGED -> "SIGNED BY RECIPIENT";
            case REVERSED -> "REVERSED - NOT VALID";
        };
        text(page, "F2", 8, M, y, "0.4 0.4 0.4", copy + "   |   " + status);
        y -= 8;
        if (doc.status() == WaybillStatus.REVERSED) {
            page.append("q 0.85 0.2 0.2 rg BT /F2 64 Tf 0.866 0.5 -0.5 0.866 150 300 Tm (REVERSED) Tj ET Q\n");
        }
        if (!first) {
            y -= 10;
        }
    }

    private void details() {
        y -= 12;
        double col = (W - 2 * M) / 3;
        double top = y;
        block(M, top, "DOCUMENT", new String[][]{
                {"Waybill date", date(doc.issuedAt())},
                {"Requisition", doc.requisitionNo()},
                {"Branch", nz(doc.branchName())},
                {"Issuing store", doc.storeName() + " (" + doc.storeCode() + ")"},
                {"Destination", nz(doc.departmentName())},
        });
        block(M + col, top, "ISSUED BY", new String[][]{
                {"Name", doc.issuedByName()},
                {"Staff ID", nz(doc.issuedByStaffNo())},
                {"Date & time", dateTime(doc.issuedAt())},
        });
        block(M + 2 * col, top, "RECEIVED BY", new String[][]{
                {"Name", doc.recipientName()},
                {"Staff ID", nz(doc.recipientStaffNo())},
                {"Department", nz(doc.departmentName())},
                {"Acknowledged", doc.acknowledgedAt() == null ? "Not yet" : dateTime(doc.acknowledgedAt())},
        });
        y = top - 6 * 12 - 16;
        if (doc.purpose() != null) {
            text(page, "F2", 8, M, y, "Purpose: ");
            text(page, "F1", 8, M + 40, y, fit(doc.purpose(), W - 2 * M - 40, 8));
            y -= 16;
        }
    }

    private void block(double x, double top, String title, String[][] rows) {
        text(page, "F2", 8, x, top, "0.55 0.35 0.15", title);
        double yy = top - 13;
        for (String[] r : rows) {
            text(page, "F1", 7, x, yy, "0.4 0.4 0.4", r[0]);
            text(page, "F2", 8, x + 62, yy, fit(r[1], (W - 2 * M) / 3 - 66, 8));
            yy -= 12;
        }
    }

    private void tableHeader() {
        page.append(String.format("0.93 0.91 0.88 rg %.1f %.1f %.1f %.1f re f 0 g\n", M, y - ROW, W - 2 * M, ROW));
        double x = M;
        for (int c = 0; c < HEAD.length; c++) {
            text(page, "F2", 7, x + 2, y - 10, fit(HEAD[c], widths[c], 7));
            x += widths[c];
        }
        y -= ROW;
    }

    private void row(WaybillLine l) {
        boolean returnable = l.classification() == IssueClassification.RETURNABLE;
        String[] cells = {l.itemCode(), l.itemName(), nz(l.categoryName()), q(l.qtyRequested()), q(l.qtyApproved()), q(l.qtyIssued()),
                l.unitCode(), returnable ? "RETURNABLE" : "NON-RETURN.", returnable ? date(l.expectedReturnDate()) : "-",
                returnable ? q(l.qtyReturned()) : "-", returnable ? q(l.qtyOutstanding()) : "-"};
        if (returnable) {
            page.append(String.format("1 0.97 0.9 rg %.1f %.1f %.1f %.1f re f 0 g\n", M, y - ROW, W - 2 * M, ROW));
        }
        double x = M;
        for (int c = 0; c < cells.length; c++) {
            text(page, c == 5 || c == 7 ? "F2" : "F1", 7.5, x + 2, y - 10, fit(cells[c], widths[c], 7.5));
            x += widths[c];
        }
        page.append(String.format("0.85 G %.1f %.1f m %.1f %.1f l S 0 G\n", M, y - ROW, W - M, y - ROW));
        y -= ROW;
    }

    private void closing(boolean signed) {
        y -= 14;
        text(page, "F1", 7.5, M, y, "Returnable lines: " + doc.returnableLines() + "    Non-returnable lines: " + doc.nonReturnableLines()
                + (doc.valueIssued() != null && doc.valueIssued().signum() > 0 ? "    Value issued at cost: " + doc.valueIssued().toPlainString() : ""));
        y -= 16;
        for (String line : wrap(doc.returnableNote(), W - 2 * M, 7.5)) {
            text(page, "F1", 7.5, M, y, "0.45 0.3 0.05", line);
            y -= 10;
        }
        for (String line : wrap(doc.nonReturnableNote(), W - 2 * M, 7.5)) {
            text(page, "F1", 7.5, M, y, "0.3 0.3 0.3", line);
            y -= 10;
        }
        y -= 8;
        page.append(String.format("0.98 0.97 0.95 rg 0.8 G %.1f %.1f %.1f %.1f re B 0 g 0 G\n", M, y - 130, W - 2 * M, 130.0));
        double inner = y - 14;
        text(page, "F2", 8, M + 10, inner, "RECIPIENT ACKNOWLEDGEMENT");
        inner -= 13;
        for (String line : wrap(doc.acknowledgementText(), W - 2 * M - 20, 8.5)) {
            text(page, "F1", 8.5, M + 10, inner, line);
            inner -= 11;
        }
        double sigTop = inner - 6;
        text(page, "F1", 7, M + 10, sigTop - 62, "0.4 0.4 0.4", "Signature");
        page.append(String.format("0.6 G %.1f %.1f m %.1f %.1f l S 0 G\n", M + 10, sigTop - 54, M + 230, sigTop - 54));
        if (signed) {
            page.append(String.format("q 200 0 0 50 %.1f %.1f cm /Im1 Do Q\n", M + 20, sigTop - 52));
        } else if (doc.status() == WaybillStatus.PENDING_ACKNOWLEDGEMENT) {
            text(page, "F2", 9, M + 20, sigTop - 30, "0.7 0.4 0.1", "Awaiting the recipient's signature");
        }
        double right = M + 260;
        text(page, "F1", 7, right, sigTop - 10, "0.4 0.4 0.4", "Signed by");
        text(page, "F2", 8.5, right + 60, sigTop - 10, signed ? nz(doc.signedByName()) : "-");
        text(page, "F1", 7, right, sigTop - 24, "0.4 0.4 0.4", "Date & time");
        text(page, "F2", 8.5, right + 60, sigTop - 24, signed ? dateTime(doc.signedAt()) : "-");
        text(page, "F1", 7, right, sigTop - 38, "0.4 0.4 0.4", "Method");
        text(page, "F2", 8.5, right + 60, sigTop - 38, doc.acknowledgementMethod() == null ? "-"
                : doc.acknowledgementMethod() == AcknowledgementMethod.OWN_SESSION ? "Recipient's own login" : "Store terminal, recipient PIN");
        if (doc.contentHash() != null) {
            text(page, "F1", 6, right, sigTop - 54, "0.5 0.5 0.5", "Document seal (SHA-256)");
            text(page, "F1", 5.5, right, sigTop - 62, "0.5 0.5 0.5", doc.contentHash());
        }
        y -= 140;
        if (doc.status() == WaybillStatus.REVERSED) {
            text(page, "F2", 8, M, y, "0.75 0.15 0.15", fit("Reversed " + dateTime(doc.reversedAt()) + " by " + nz(doc.reversedByName())
                    + ": " + nz(doc.reversalReason()), W - 2 * M, 8));
            y -= 12;
        }
        if (doc.notes() != null) {
            text(page, "F1", 7.5, M, y, fit("Remarks: " + doc.notes(), W - 2 * M, 7.5));
            y -= 14;
        } else {
            text(page, "F1", 7.5, M, y, "Remarks:");
            page.append(String.format("0.6 G %.1f %.1f m %.1f %.1f l S 0 G\n", M + 40, y - 2, W - M, y - 2));
            y -= 14;
        }
        paperSignatures();
    }

    /**
     * Lines for both parties to sign the printed copy by hand. The copy signed by both is scanned or photographed and
     * uploaded against this waybill, which completes it once the store accepts it.
     */
    private void paperSignatures() {
        y -= 18;
        double half = (W - 2 * M) / 2;
        String[] parties = {"ISSUED BY (store officer)", "RECEIVED BY (receiving officer)"};
        String[] names = {doc.issuedByName(), doc.recipientName()};
        for (int i = 0; i < 2; i++) {
            double x = M + i * half;
            text(page, "F2", 8, x, y, "0.55 0.35 0.15", parties[i]);
            text(page, "F1", 7.5, x, y - 14, "Name: " + nz(names[i]));
            text(page, "F1", 7, x, y - 40, "0.4 0.4 0.4", "Signature");
            page.append(String.format("0.6 G %.1f %.1f m %.1f %.1f l S 0 G\n", x + 45, y - 40, x + half - 20, y - 40));
            text(page, "F1", 7, x, y - 58, "0.4 0.4 0.4", "Date");
            page.append(String.format("0.6 G %.1f %.1f m %.1f %.1f l S 0 G\n", x + 45, y - 58, x + half - 20, y - 58));
        }
        y -= 72;
        text(page, "F1", 7, M, y, "0.45 0.45 0.45", "After both parties sign, upload a scan or photo of this copy against waybill "
                + doc.number() + " in the store module.");
        y -= 10;
    }

    // ------------------------------------------------------------ text helpers

    private String date(java.time.LocalDate d) {
        return d == null ? "-" : DATE.format(d);
    }

    private String date(Instant i) {
        return i == null ? "-" : DATE.format(i.atZone(zone));
    }

    private String dateTime(Instant i) {
        return i == null ? "-" : DATE_TIME.format(i.atZone(zone));
    }

    private static String q(BigDecimal v) {
        return v == null ? "-" : v.stripTrailingZeros().toPlainString();
    }

    private static String nz(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    private static double width(String s, double size, boolean bold) {
        return s.length() * size * (bold ? 0.58 : 0.52);
    }

    static String fit(String value, double width, double size) {
        if (value == null) return "";
        int max = (int) Math.floor((width - 4) / (size * 0.52));
        if (value.length() <= max) return value;
        return max <= 1 ? "" : value.substring(0, max - 1) + "~";
    }

    private static List<String> wrap(String text, double width, double size) {
        int max = (int) Math.floor(width / (size * 0.5));
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (current.length() + word.length() + 1 > max && current.length() > 0) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (current.length() > 0) current.append(' ');
            current.append(word);
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    private static void text(StringBuilder page, String font, double size, double x, double y, String value) {
        text(page, font, size, x, y, null, value);
    }

    private static void text(StringBuilder page, String font, double size, double x, double y, String rgb, String value) {
        if (rgb != null) page.append(rgb).append(" rg ");
        page.append(String.format("BT /%s %.1f Tf %.1f %.1f Td (%s) Tj ET", font, size, x, y, escape(value)));
        page.append(rgb != null ? " 0 g\n" : "\n");
    }

    private static String escape(String text) {
        StringBuilder sb = new StringBuilder();
        for (char c : (text == null ? "" : text).toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') sb.append('\\');
            sb.append(c < 32 || c > 255 ? '?' : c);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ image + file assembly

    private record Image(int width, int height, byte[] deflated) {
        static Image from(byte[] png) {
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
                if (img == null) return null;
                byte[] rgb = new byte[img.getWidth() * img.getHeight() * 3];
                int i = 0;
                for (int yy = 0; yy < img.getHeight(); yy++) {
                    for (int xx = 0; xx < img.getWidth(); xx++) {
                        int p = img.getRGB(xx, yy);
                        rgb[i++] = (byte) ((p >> 16) & 0xFF);
                        rgb[i++] = (byte) ((p >> 8) & 0xFF);
                        rgb[i++] = (byte) (p & 0xFF);
                    }
                }
                Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
                deflater.setInput(rgb);
                deflater.finish();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                while (!deflater.finished()) {
                    out.write(buffer, 0, deflater.deflate(buffer));
                }
                deflater.end();
                return new Image(img.getWidth(), img.getHeight(), out.toByteArray());
            } catch (IOException e) {
                return null;
            }
        }
    }

    private byte[] assemble(Image image) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        write(out, "%PDF-1.4\n");
        // 1 catalog, 2 pages, 3 font, 4 bold font, 5 image (or empty), then page/content pairs
        int firstPage = 6;
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) kids.append(firstPage + i * 2).append(" 0 R ");
        object(out, offsets, "<< /Type /Catalog /Pages 2 0 R >>");
        object(out, offsets, "<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>");
        object(out, offsets, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
        object(out, offsets, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");
        if (image != null) {
            offsets.add(out.size());
            write(out, "5 0 obj\n<< /Type /XObject /Subtype /Image /Width " + image.width() + " /Height " + image.height()
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length " + image.deflated().length + " >>\nstream\n");
            out.writeBytes(image.deflated());
            write(out, "\nendstream\nendobj\n");
        } else {
            object(out, offsets, "<< >>");
        }
        String xobject = image != null ? " /XObject << /Im1 5 0 R >>" : "";
        for (int i = 0; i < pages.size(); i++) {
            int content = firstPage + i * 2 + 1;
            object(out, offsets, String.format("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.0f %.0f] /Resources << /Font << /F1 3 0 R /F2 4 0 R >>%s >> /Contents %d 0 R >>",
                    W, H, xobject, content));
            byte[] bytes = pages.get(i).toString().getBytes(StandardCharsets.ISO_8859_1);
            offsets.add(out.size());
            write(out, offsets.size() + " 0 obj\n<< /Length " + bytes.length + " >>\nstream\n");
            out.writeBytes(bytes);
            write(out, "\nendstream\nendobj\n");
        }
        int xref = out.size();
        write(out, "xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) write(out, String.format("%010d 00000 n \n", offset));
        write(out, "trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void object(ByteArrayOutputStream out, List<Integer> offsets, String body) {
        offsets.add(out.size());
        write(out, offsets.size() + " 0 obj\n" + body + "\nendobj\n");
    }

    private static void write(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
    }
}
