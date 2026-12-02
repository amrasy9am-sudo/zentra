package my.zentra.company;

import my.zentra.common.ApiException;
import my.zentra.common.Current;
import my.zentra.common.Time;
import my.zentra.helpdesk.TicketCategory;
import my.zentra.helpdesk.TicketCategoryRepository;
import my.zentra.leave.LeaveType;
import my.zentra.leave.LeaveTypeRepository;
import my.zentra.statutory.RuleSet;
import my.zentra.statutory.StatutoryRules;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/settings")
public class CompanyController {
    private final CompanyRepository companies;
    private final LeaveTypeRepository leaveTypes;
    private final TicketCategoryRepository categories;

    public CompanyController(CompanyRepository companies, LeaveTypeRepository leaveTypes, TicketCategoryRepository categories) {
        this.companies = companies;
        this.leaveTypes = leaveTypes;
        this.categories = categories;
    }

    public record Settings(Company company, List<LeaveType> leaveTypes, List<TicketCategory> ticketCategories, RuleSet activeRules, List<String> ruleVersions, List<RuleSet> rules) {
    }

    @GetMapping
    public Settings settings() {
        Long cid = Current.user().companyId();
        Company c = companies.findById(cid).orElseThrow(() -> ApiException.notFound("Company"));
        return new Settings(c, leaveTypes.findByCompanyIdOrderByIdAsc(cid), categories.findByCompanyIdOrderByIdAsc(cid),
                StatutoryRules.forMonth(Time.thisMonth()), StatutoryRules.all().stream().map(RuleSet::version).toList(), StatutoryRules.all());
    }
}
