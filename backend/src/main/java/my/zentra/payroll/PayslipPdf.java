package my.zentra.payroll;

import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import my.zentra.common.Mask;
import my.zentra.company.Company;
import my.zentra.employee.Employee;
import my.zentra.statutory.PayrollEngine.PayItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Renders a one-page A4 payslip in the ZENTRA print style: navy rules, no fills except the net pay bar. */
@Component
public class PayslipPdf {
    private static final Color NAVY = new Color(0x16, 0x30, 0x7A);
    private static final Color INK = new Color(0x1A, 0x1D, 0x24);
    private static final Color MUTED = new Color(0x5E, 0x63, 0x6E);
    private static final Color RULE = new Color(0xE2, 0xE4, 0xDE);
    private static final DecimalFormat RM = new DecimalFormat("#,##0.00");

    private final Font title = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, NAVY);
    private final Font h = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, INK);
    private final Font body = FontFactory.getFont(FontFactory.HELVETICA, 9, INK);
    private final Font small = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, MUTED);
    private final Font netFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13, Color.WHITE);
    private final String publicUrl;

    public PayslipPdf(@Value("${zentra.public-url:}") String publicUrl) {
        this.publicUrl = publicUrl == null ? "" : publicUrl.replaceAll("/+$", "");
    }

    public byte[] render(Payslip p, Company c, Employee e, PayrollRun run, List<PayItem> items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 48, 48, 48, 48);
        PdfWriter.getInstance(doc, out);
        doc.open();
        String month = YearMonth.parse(p.period).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));

        PdfPTable head = new PdfPTable(new float[]{3, 2});
        head.setWidthPercentage(100);
        PdfPCell left = cell(null, Rectangle.NO_BORDER);
        left.addElement(new Paragraph(c.name, title));
        left.addElement(new Paragraph("SSM " + nz(c.ssmNo) + "   EPF " + nz(c.epfNo) + "   PERKESO " + nz(c.socsoCode) + "   LHDN " + nz(c.lhdnNo), small));
        head.addCell(left);
        PdfPCell right = cell(null, Rectangle.NO_BORDER);
        Paragraph pr = new Paragraph("Payslip for " + month, h);
        pr.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(pr);
        Paragraph pd = new Paragraph("Paid on " + run.payDate + (p.verificationCode == null ? "   (draft)" : ""), small);
        pd.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(pd);
        head.addCell(right);
        doc.add(head);
        doc.add(rule());

        PdfPTable who = new PdfPTable(4);
        who.setWidthPercentage(100);
        who.setSpacingBefore(6);
        kv(who, "Employee", e.fullName);
        kv(who, "Employee no.", e.employeeNo);
        kv(who, "IC", Mask.ic(e.icNo));
        kv(who, "Position", e.position);
        kv(who, "Bank", nz(e.bankName) + " " + Mask.last4(e.bankAccount));
        kv(who, "Rule set", p.ruleVersion);
        doc.add(who);

        PdfPTable cols = new PdfPTable(2);
        cols.setWidthPercentage(100);
        cols.setSpacingBefore(14);
        PdfPTable earn = lines("Earnings");
        line(earn, "Basic salary", p.basicPaid);
        for (PayItem i : items) if (i.amount().signum() > 0) line(earn, i.label(), i.amount());
        total(earn, "Gross pay", p.gross);
        PdfPTable ded = lines("Deductions");
        line(ded, "EPF (employee)", p.epfEe);
        line(ded, "SOCSO (employee)", p.socsoEe);
        line(ded, "EIS (employee)", p.eisEe);
        if (p.skbbkEe.signum() > 0) line(ded, "SKBBK (employee)", p.skbbkEe);
        line(ded, "PCB / MTD", p.pcb);
        if (p.zakat.signum() > 0) line(ded, "Zakat", p.zakat);
        for (PayItem i : items) if (i.amount().signum() < 0) line(ded, i.label(), i.amount().abs());
        total(ded, "Total deductions", p.totalDeductions);
        PdfPCell a = cell(null, Rectangle.NO_BORDER);
        a.setPaddingRight(10);
        a.addElement(earn);
        PdfPCell b = cell(null, Rectangle.NO_BORDER);
        b.setPaddingLeft(10);
        b.addElement(ded);
        cols.addCell(a);
        cols.addCell(b);
        doc.add(cols);

        PdfPTable net = new PdfPTable(new float[]{3, 2});
        net.setWidthPercentage(100);
        net.setSpacingBefore(14);
        PdfPCell n1 = new PdfPCell(new Phrase("Net pay", netFont));
        PdfPCell n2 = new PdfPCell(new Phrase("RM " + RM.format(p.net), netFont));
        for (PdfPCell x : new PdfPCell[]{n1, n2}) {
            x.setBackgroundColor(NAVY);
            x.setBorder(Rectangle.NO_BORDER);
            x.setPadding(10);
        }
        n2.setHorizontalAlignment(Element.ALIGN_RIGHT);
        net.addCell(n1);
        net.addCell(n2);
        doc.add(net);

        PdfPTable er = lines("Employer contributions (not deducted from you)");
        er.setSpacingBefore(14);
        line(er, "EPF (employer)", p.epfEr);
        line(er, "SOCSO (employer)", p.socsoEr);
        line(er, "EIS (employer)", p.eisEr);
        if (p.hrdLevy.signum() > 0) line(er, "HRD Corp levy", p.hrdLevy);
        total(er, "Total cost to employer", p.employerCost);
        doc.add(er);

        doc.add(new Paragraph(" "));
        doc.add(rule());
        String verify = p.verificationCode == null
                ? "This is a draft. It becomes verifiable once the payroll run is locked."
                : publicUrl.isEmpty() ? "Verification code " + p.verificationCode + "."
                : "Verify this payslip at " + publicUrl + "/verify?code=" + p.verificationCode + ".";
        doc.add(new Paragraph(verify + " Computer-generated; no signature required.", small));
        doc.close();
        return out.toByteArray();
    }

    private PdfPTable lines(String heading) {
        PdfPTable t = new PdfPTable(new float[]{3, 2});
        t.setWidthPercentage(100);
        PdfPCell c = new PdfPCell(new Phrase(heading, h));
        c.setColspan(2);
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(NAVY);
        c.setBorderWidth(1f);
        c.setPaddingBottom(5);
        t.addCell(c);
        return t;
    }

    private void line(PdfPTable t, String label, BigDecimal v) {
        PdfPCell l = cell(new Phrase(label, body), Rectangle.BOTTOM);
        PdfPCell r = cell(new Phrase(RM.format(v), body), Rectangle.BOTTOM);
        r.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(l);
        t.addCell(r);
    }

    private void total(PdfPTable t, String label, BigDecimal v) {
        PdfPCell l = cell(new Phrase(label, h), Rectangle.NO_BORDER);
        PdfPCell r = cell(new Phrase(RM.format(v), h), Rectangle.NO_BORDER);
        r.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(l);
        t.addCell(r);
    }

    private void kv(PdfPTable t, String k, String v) {
        t.addCell(cell(new Phrase(k, small), Rectangle.NO_BORDER));
        t.addCell(cell(new Phrase(v == null ? "" : v, body), Rectangle.NO_BORDER));
    }

    private PdfPCell cell(Phrase ph, int border) {
        PdfPCell c = ph == null ? new PdfPCell() : new PdfPCell(ph);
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
