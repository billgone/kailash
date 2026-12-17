UPDATE ka_operation SET status = 'SENT' WHERE status IN ('PENDING', 'DISPATCHED');
