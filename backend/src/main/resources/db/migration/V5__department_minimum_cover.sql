-- Minimum share of a department that must be at work on a working day. The calendar, the break planner and leave
-- approvals warn when approved and pending leave would take a team below it.
alter table departments add column min_cover_pct integer not null default 60;
alter table departments add constraint departments_min_cover_pct_range check (min_cover_pct between 0 and 100);
