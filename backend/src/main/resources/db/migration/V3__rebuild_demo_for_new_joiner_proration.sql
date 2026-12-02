-- First-month pay is now pro-rated for people who join part-way through a month; rebuild the demo tenant on start.
delete from companies where name = 'Teraju Logistik Sdn Bhd';
