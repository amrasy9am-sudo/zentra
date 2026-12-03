package my.zentra.documents;

import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import my.zentra.company.Company;
import my.zentra.employee.Employee;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Borang EA and staff letters, in the same print style as the payslip. */
@Component
public class DocumentPdf {
    private static final Color NAVY = new Color(0x16, 0x30, 0x7A);
    private static final Color INK = new Color(0x1A, 0x1D, 0x24);
    private static final Color MUTED = new Color(0x5E, 0x63, 0x6E);
    private static final Color RULE = new Color(0xE2, 0xE4, 0xDE);
    private static final DecimalFormat RM = new DecimalFormat("#,##0.00");
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, NAVY);
    private final Font h = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, INK);
    private final Font body = FontFactory.getFont(FontFactory.HELVETICA, 9, INK);
    private final Font letterBody = FontFactory.getFont(FontFactory.HELVETICA, 10.5f, INK);
    private final Font letterBold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10.5f, INK);
    private final Font small = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, MUTED);
    private final String publicUrl;

    public DocumentPdf(@Value("${zentra.public-url:}") String publicUrl) {
        this.publicUrl = publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }

    public byte[] ea(EaForm f, Company c) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 48, 48, 44, 44);
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph("BORANG EA", title));
        doc.add(new Paragraph("Penyata Saraan daripada Penggajian bagi tahun berakhir 31 Disember " + f.year()
                + "  /  Statement of remuneration from employment for the year ended 31 December " + f.year(), body));
        if (!f.complete()) {
            Paragraph d = new Paragraph("DRAFT: " + String.join(", ", f.draftMonths()) + " not yet locked. The final form is issued once December's payroll is locked, and by 28 February "
                    + (f.year() + 1) + " at the latest.", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, new Color(0xA2, 0x3B, 0x2A)));
            d.setSpacingBefore(6);
            doc.add(d);
        }
        doc.add(rule());

        PdfPTable who = new PdfPTable(new float[]{1.3f, 2.2f, 1.3f, 2.2f});
        who.setWidthPercentage(100);
        who.setSpacingBefore(6);
        kv(who, "Employer", c.name);
        kv(who, "Employer no. (E)", c.lhdnNo);
        kv(who, "Employee", f.name());
        kv(who, "Staff no.", f.employeeNo());
        kv(who, "IC / passport", f.icNo());
        kv(who, "Position", f.position());
        kv(who, "Date joined", f.joinDate());
        kv(who, "Months on payroll", String.valueOf(f.months().size()));
        doc.add(who);

        PdfPTable b = section("B  Employment income, benefits and accommodation");
        row(b, "1(a)", "Gross salary, wages or leave pay (including overtime pay)", f.salary());
        row(b, "1(b)", "Fees, commission or bonus", f.bonusCommission());
        row(b, "1(c)", "Gross tips, perquisites, awards or other allowances", f.allowances());
        totalRow(b, "TOTAL", f.grossIncome());
        doc.add(b);

        PdfPTable d = section("D  Total deductions");
        row(d, "1", "Monthly tax deductions (PCB) remitted to LHDN", f.pcb());
        row(d, "2", "CP 38 deductions", BigDecimal.ZERO);
        row(d, "3", "Zakat paid through salary deduction", f.zakat());
        doc.add(d);

        PdfPTable e = section("E  Contributions paid by the employee to approved funds");
        row(e, "1", "EPF (KWSP), compulsory employee share", f.epf());
        row(e, "2", "PERKESO: SOCSO and EIS, employee share", f.perkeso());
        if (f.skbbk().signum() > 0) row(e, "", "PERKESO: LINDUNG 24 Jam (SKBBK), employee share", f.skbbk());
        doc.add(e);

        PdfPTable g = section("F  Tax-exempt allowances and reimbursements (for information)");
        row(g, "", "Tax-exempt allowances paid with salary", f.exemptAllowances());
        row(g, "", "Work expenses reimbursed through payroll (not income)", f.reimbursed());
        doc.add(g);

        doc.add(new Paragraph(" "));
        doc.add(rule());
        doc.add(new Paragraph("Prepared by ZENTRA from the " + f.year() + " payroll (" + String.join(", ", f.months())
                + "). Keep this form for your e-Filing; do not send it to LHDN. Computer-generated; no signature required.", small));
        doc.close();
        return out.toByteArray();
    }

    public byte[] letter(Letter l, Company c, Employee e, String hrName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 64, 64, 56, 56);
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph(c.name, title));
        doc.add(new Paragraph("Company no. " + nz(c.ssmNo) + "   " + nz(c.state) + ", Malaysia", small));
        doc.add(rule());

        LocalDate issued = l.createdAt.atZone(my.zentra.common.Time.MYT).toLocalDate();
        Paragraph meta = new Paragraph("Our ref: " + l.code + "\nDate: " + issued.format(LONG), letterBody);
        meta.setSpacingBefore(10);
        doc.add(meta);
        Paragraph to = new Paragraph((l.addressee == null || l.addressee.isBlank() ? "To whom it may concern" : l.addressee), letterBody);
        to.setSpacingBefore(14);
        doc.add(to);

        boolean salary = "SALARY_CONFIRMATION".equals(l.kind);
        Paragraph subject = new Paragraph(salary ? "CONFIRMATION OF EMPLOYMENT AND SALARY" : "CONFIRMATION OF EMPLOYMENT", letterBold);
        subject.setSpacingBefore(14);
        doc.add(subject);
        Paragraph subject2 = new Paragraph(e.fullName.toUpperCase(Locale.ROOT) + " (" + e.icNo + ")", letterBold);
        doc.add(subject2);

        String status = "PROBATION".equals(e.status) ? "on probation" : "a permanent, full-time employee";
        StringBuilder sb = new StringBuilder();
        sb.append("This is to confirm that the person named above has been employed by ").append(c.name)
                .append(" since ").append(e.joinDate.format(LONG)).append(" and is currently ").append(status)
                .append(", holding the position of ").append(l.position).append(".");
        if (salary) sb.append(" Their current basic salary is RM").append(RM.format(l.basicSalary))
                .append(" a month, before statutory deductions, paid by bank transfer on the ").append(ordinal(c.payDay)).append(" of each month.");
        Paragraph p1 = new Paragraph(sb.toString(), letterBody);
        p1.setSpacingBefore(12);
        p1.setLeading(15);
        doc.add(p1);
        if (l.purpose != null && !l.purpose.isBlank()) {
            Paragraph p2 = new Paragraph("This letter is issued at the employee's request for the purpose of: " + l.purpose + ".", letterBody);
            p2.setSpacingBefore(8);
            p2.setLeading(15);
            doc.add(p2);
        }
        Paragraph p3 = new Paragraph("For any further information, please contact our Human Resources department.", letterBody);
        p3.setSpacingBefore(8);
        doc.add(p3);

        Paragraph sign = new Paragraph("Yours faithfully,\n\n\n" + hrName + "\nHuman Resources\n" + c.name, letterBody);
        sign.setSpacingBefore(18);
        sign.setLeading(15);
        doc.add(sign);

        Paragraph foot = new Paragraph(publicUrl.isEmpty()
                ? "Verification code " + l.code + ". This letter is computer-generated and valid without a signature."
                : "Check that this letter is genuine at " + publicUrl + "/verify?code=" + l.code + ". This letter is computer-generated and valid without a signature.", small);
        foot.setSpacingBefore(40);
        doc.add(foot);
        doc.close();
        return out.toByteArray();
    }

    static String ordinal(int d) {
        if (d % 100 >= 11 && d % 100 <= 13) return d + "th";
        return d + switch (d % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
    }

    private PdfPTable section(String heading) {
        PdfPTable t = new PdfPTable(new float[]{0.5f, 5, 1.6f});
        t.setWidthPercentage(100);
        t.setSpacingBefore(14);
        PdfPCell c = new PdfPCell(new Phrase(heading, h));
        c.setColspan(3);
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(NAVY);
        c.setBorderWidth(1f);
        c.setPaddingBottom(5);
        t.addCell(c);
        return t;
    }

    private void row(PdfPTable t, String ref, String label, BigDecimal v) {
        t.addCell(cell(new Phrase(ref, small), Rectangle.BOTTOM));
        t.addCell(cell(new Phrase(label, body), Rectangle.BOTTOM));
        PdfPCell r = cell(new Phrase(RM.format(v), body), Rectangle.BOTTOM);
        r.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(r);
    }

    private void totalRow(PdfPTable t, String label, BigDecimal v) {
        t.addCell(cell(new Phrase("", h), Rectangle.NO_BORDER));
        t.addCell(cell(new Phrase(label, h), Rectangle.NO_BORDER));
        PdfPCell r = cell(new Phrase(RM.format(v), h), Rectangle.NO_BORDER);
        r.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(r);
    }

    private void kv(PdfPTable t, String k, String v) {
        t.addCell(cell(new Phrase(k, small), Rectangle.NO_BORDER));
        t.addCell(cell(new Phrase(v == null ? "" : v, body), Rectangle.NO_BORDER));
    }

    private PdfPCell cell(Phrase ph, int border) {
        PdfPCell c = new PdfPCell(ph);
        c.setBorder(border);
        c.setBorderColor(RULE);
        c.setPaddingTop(4);
        c.setPaddingBottom(4);
        return c;
    }

    private Paragraph rule() {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        PdfPCell c = new PdfPCell(new Phrase(" ", small));
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(RULE);
        c.setFixedHeight(4);
        t.addCell(c);
        Paragraph p = new Paragraph();
        p.add(t);
        return p;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
