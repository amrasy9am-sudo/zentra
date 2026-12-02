-- ZENTRA schema v1. Every business table carries company_id (tenant).

create table companies (
    id              bigserial primary key,
    name            varchar(160) not null,
    ssm_no          varchar(40),
    epf_no          varchar(40),
    socso_code      varchar(20),
    lhdn_no         varchar(20),
    hrd_registered  boolean not null default true,
    pay_day         int not null default 28,
    state           varchar(40) not null default 'Selangor',
    created_at      timestamptz not null default now()
);

create table departments (
    id               bigserial primary key,
    company_id       bigint not null references companies(id) on delete cascade,
    name             varchar(80) not null,
    head_employee_id bigint
);
create index ix_departments_company on departments(company_id);

create table employees (
    id              bigserial primary key,
    company_id      bigint not null references companies(id) on delete cascade,
    department_id   bigint references departments(id),
    manager_id      bigint,
    employee_no     varchar(20) not null,
    full_name       varchar(120) not null,
    email           varchar(160),
    ic_no           varchar(20),
    birth_date      date not null,
    citizen         boolean not null default true,
    position        varchar(80) not null,
    join_date       date not null,
    status          varchar(20) not null default 'ACTIVE',
    basic_salary    numeric(12,2) not null,
    marital         varchar(40) not null default 'SINGLE',
    children        int not null default 0,
    bank_name       varchar(60),
    bank_account    varchar(40),
    created_at      timestamptz not null default now()
);
create index ix_employees_company on employees(company_id);
create unique index ux_employees_no on employees(company_id, employee_no);

create table users (
    id            bigserial primary key,
    company_id    bigint not null references companies(id) on delete cascade,
    employee_id   bigint references employees(id) on delete set null,
    email         varchar(160) not null unique,
    password_hash varchar(100) not null,
    role          varchar(20) not null,
    display_name  varchar(120) not null,
    demo          boolean not null default false,
    created_at    timestamptz not null default now()
);

create table salary_items (
    id          bigserial primary key,
    company_id  bigint not null references companies(id) on delete cascade,
    employee_id bigint not null references employees(id) on delete cascade,
    code        varchar(30) not null,
    label       varchar(80) not null,
    amount      numeric(12,2) not null,
    recurring   boolean not null default true,
    period      varchar(7),
    epf         boolean not null default true,
    socso       boolean not null default true,
    pcb         boolean not null default true,
    additional  boolean not null default false
);
create index ix_salary_items_employee on salary_items(employee_id);

create table leave_types (
    id             bigserial primary key,
    company_id     bigint not null references companies(id) on delete cascade,
    code           varchar(20) not null,
    name           varchar(60) not null,
    days_per_year  int not null,
    paid           boolean not null default true,
    needs_document boolean not null default false
);

create table leave_requests (
    id            bigserial primary key,
    company_id    bigint not null references companies(id) on delete cascade,
    employee_id   bigint not null references employees(id) on delete cascade,
    leave_type_id bigint not null references leave_types(id),
    start_date    date not null,
    end_date      date not null,
    days          numeric(4,1) not null,
    reason        varchar(400),
    status        varchar(20) not null default 'PENDING',
    approver_name varchar(120),
    comment       varchar(400),
    decided_at    timestamptz,
    created_at    timestamptz not null default now()
);
create index ix_leave_company on leave_requests(company_id, start_date);

create table attendance_logs (
    id          bigserial primary key,
    company_id  bigint not null references companies(id) on delete cascade,
    employee_id bigint not null references employees(id) on delete cascade,
    work_date   date not null,
    clock_in    timestamptz,
    clock_out   timestamptz,
    source      varchar(20) not null default 'WEB',
    location    varchar(60)
);
create index ix_attendance_company_date on attendance_logs(company_id, work_date);

create table payroll_runs (
    id             bigserial primary key,
    company_id     bigint not null references companies(id) on delete cascade,
    period         varchar(7) not null,
    pay_date       date not null,
    status         varchar(20) not null default 'DRAFT',
    employee_count int not null default 0,
    gross          numeric(14,2) not null default 0,
    net            numeric(14,2) not null default 0,
    employer_cost  numeric(14,2) not null default 0,
    epf_total      numeric(14,2) not null default 0,
    perkeso_total  numeric(14,2) not null default 0,
    pcb_total      numeric(14,2) not null default 0,
    hrd_total      numeric(14,2) not null default 0,
    open_flags     int not null default 0,
    locked_by      varchar(120),
    locked_at      timestamptz,
    created_at     timestamptz not null default now()
);
create unique index ux_runs_period on payroll_runs(company_id, period);

create table payslips (
    id                  bigserial primary key,
    company_id          bigint not null references companies(id) on delete cascade,
    run_id              bigint not null references payroll_runs(id) on delete cascade,
    employee_id         bigint not null references employees(id) on delete cascade,
    period              varchar(7) not null,
    basic_paid          numeric(12,2) not null,
    gross               numeric(12,2) not null,
    epf_ee              numeric(12,2) not null,
    epf_er              numeric(12,2) not null,
    socso_ee            numeric(12,2) not null,
    socso_er            numeric(12,2) not null,
    eis_ee              numeric(12,2) not null,
    eis_er              numeric(12,2) not null,
    skbbk_ee            numeric(12,2) not null,
    pcb                 numeric(12,2) not null,
    zakat               numeric(12,2) not null,
    other_deductions    numeric(12,2) not null,
    total_deductions    numeric(12,2) not null,
    net                 numeric(12,2) not null,
    hrd_levy            numeric(12,2) not null,
    employer_cost       numeric(12,2) not null,
    pcb_normal          numeric(12,2) not null,
    rule_version        varchar(20) not null,
    flags               varchar(400) not null default '',
    acknowledged        boolean not null default false,
    acknowledge_note    varchar(300),
    items_json          text not null default '[]',
    trace_json          text not null default '[]',
    verification_code   varchar(20)
);
create index ix_payslips_run on payslips(run_id);
create index ix_payslips_employee on payslips(employee_id, period);

create table ticket_categories (
    id         bigserial primary key,
    company_id bigint not null references companies(id) on delete cascade,
    name       varchar(60) not null,
    sla_hours  int not null
);

create table tickets (
    id                    bigserial primary key,
    company_id            bigint not null references companies(id) on delete cascade,
    number                varchar(12) not null,
    requester_employee_id bigint not null references employees(id) on delete cascade,
    assignee_user_id      bigint references users(id) on delete set null,
    category_id           bigint not null references ticket_categories(id),
    subject               varchar(160) not null,
    priority              varchar(10) not null default 'NORMAL',
    status                varchar(20) not null default 'OPEN',
    sla_due_at            timestamptz not null,
    first_response_at     timestamptz,
    resolved_at           timestamptz,
    linked_type           varchar(20),
    linked_id             bigint,
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now()
);
create index ix_tickets_company on tickets(company_id, status);

create table ticket_messages (
    id          bigserial primary key,
    company_id  bigint not null references companies(id) on delete cascade,
    ticket_id   bigint not null references tickets(id) on delete cascade,
    author_name varchar(120) not null,
    author_role varchar(20) not null,
    body        text not null,
    internal    boolean not null default false,
    created_at  timestamptz not null default now()
);

create table audit_logs (
    id         bigserial primary key,
    company_id bigint not null references companies(id) on delete cascade,
    actor      varchar(120) not null,
    action     varchar(20) not null,
    entity     varchar(80) not null,
    detail     varchar(600),
    created_at timestamptz not null default now()
);
create index ix_audit_company on audit_logs(company_id, created_at desc);
