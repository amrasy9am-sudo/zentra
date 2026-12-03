package my.zentra.documents;

import java.math.BigDecimal;
import java.util.List;

/**
 * The figures on Borang EA (statement of remuneration from employment) for one employee and year, built from the
 * year's payslips. Expense reimbursements are not income and stay out of it.
 */
public record EaForm(int year, Long employeeId, String name, String employeeNo, String position, String icNo, String joinDate,
                     BigDecimal salary, BigDecimal bonusCommission, BigDecimal allowances, BigDecimal grossIncome, BigDecimal exemptAllowances,
                     BigDecimal pcb, BigDecimal zakat, BigDecimal epf, BigDecimal perkeso, BigDecimal skbbk, BigDecimal reimbursed,
                     List<String> months, List<String> draftMonths, boolean complete) {
}
