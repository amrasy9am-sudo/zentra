-- LINDUNG 24 Jam (SKBBK) became voluntary for Malaysians on 10 July 2026; non-Malaysians must still contribute.
alter table employees add column skbbk_opt_out boolean not null default false;

-- The demo tenant was built with the earlier PERKESO rounding; drop it so the app reseeds it on start.
delete from companies where name = 'Teraju Logistik Sdn Bhd';
