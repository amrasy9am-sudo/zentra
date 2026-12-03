-- Overtime: logged by the employee, approved by the manager, paid through payroll at Employment Act rates.
create table overtime_requests (
    id            bigserial primary key,
    company_id    bigint not null references companies (id) on delete cascade,
    employee_id   bigint not null references employees (id) on delete cascade,
    work_date     date not null,
    hours         numeric(5, 2) not null,
    day_type      varchar(20) not null,
    multiplier    numeric(4, 2) not null,
    hourly_rate   numeric(12, 4) not null,
    amount        numeric(12, 2) not null,
    reason        varchar(400),
    status        varchar(20) not null,
    approver_name varchar(160),
    comment       varchar(400),
    decided_at    timestamptz,
    paid_period   varchar(7),
    created_at    timestamptz not null default now()
);
create index overtime_company_idx on overtime_requests (company_id, status);
create index overtime_employee_idx on overtime_requests (employee_id, work_date);

-- Expense claims: receipt photo, manager then HR approval, reimbursed with the next payroll.
create table expense_claims (
    id            bigserial primary key,
    company_id    bigint not null references companies (id) on delete cascade,
    employee_id   bigint not null references employees (id) on delete cascade,
    category      varchar(20) not null,
    expense_date  date not null,
    description   varchar(400) not null,
    km            numeric(8, 1),
    amount        numeric(12, 2) not null,
    receipt_name  varchar(200),
    receipt_type  varchar(80),
    status        varchar(20) not null,
    manager_name  varchar(160),
    manager_at    timestamptz,
    hr_name       varchar(160),
    hr_at         timestamptz,
    comment       varchar(400),
    paid_period   varchar(7),
    created_at    timestamptz not null default now()
);
create index claims_company_idx on expense_claims (company_id, status);
create index claims_employee_idx on expense_claims (employee_id, expense_date);
create table claim_receipts (
    claim_id bigint primary key references expense_claims (id) on delete cascade,
    data     bytea not null
);

-- Announcements replace the WhatsApp group: HR posts, staff acknowledge, HR sees who has not read.
create table announcements (
    id           bigserial primary key,
    company_id   bigint not null references companies (id) on delete cascade,
    title        varchar(160) not null,
    body         text not null,
    author_name  varchar(160) not null,
    requires_ack boolean not null default false,
    pinned       boolean not null default false,
    created_at   timestamptz not null default now()
);
create table announcement_reads (
    announcement_id bigint not null references announcements (id) on delete cascade,
    employee_id     bigint not null references employees (id) on delete cascade,
    read_at         timestamptz not null default now(),
    primary key (announcement_id, employee_id)
);

-- Letters staff generate for themselves (bank loans, visas, rentals); the code lets a bank check it online.
create table letters (
    id           bigserial primary key,
    company_id   bigint not null references companies (id) on delete cascade,
    employee_id  bigint not null references employees (id) on delete cascade,
    kind         varchar(30) not null,
    addressee    varchar(160),
    purpose      varchar(200),
    code         varchar(20) not null unique,
    basic_salary numeric(12, 2) not null,
    position     varchar(160) not null,
    created_at   timestamptz not null default now()
);

-- rebuild the demo tenant with the new workflows
delete from companies where name = 'Teraju Logistik Sdn Bhd';
