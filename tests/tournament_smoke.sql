-- Run after tournament migration in a throwaway tournament database.
BEGIN;
DO $$
BEGIN
    IF technical_rank_level('BEGINNER') <> technical_rank_level('GUP_10') OR
       technical_rank_level('GUP_6') <> 5 OR technical_rank_level('DAN_9') <> 19 THEN
        RAISE EXCEPTION 'qualification mapping failed';
    END IF;
END $$;
INSERT INTO clubs(id,name) VALUES ('10000000-0000-4000-8000-000000000001','Тест');
INSERT INTO athletes(id,last_name,first_name,birth_date,sex,technical_rank,club_id) VALUES
('20000000-0000-4000-8000-000000000001','Тестов','Тест','2016-01-01','MALE','GUP_10','10000000-0000-4000-8000-000000000001');
INSERT INTO entries(id,athlete_id,discipline_id) VALUES
('30000000-0000-4000-8000-000000000001','20000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000001'),
('30000000-0000-4000-8000-000000000002','20000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000002');
DO $$
BEGIN
    BEGIN
        INSERT INTO entries(id,athlete_id,discipline_id) VALUES
        ('30000000-0000-4000-8000-000000000003','20000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000001');
        RAISE EXCEPTION 'duplicate entry allowed';
    EXCEPTION WHEN unique_violation THEN NULL;
    END;
END $$;
UPDATE entries SET status = 'WITHDRAWN' WHERE id = '30000000-0000-4000-8000-000000000002';
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM entries WHERE id = '30000000-0000-4000-8000-000000000001' AND status = 'REGISTERED') THEN
        RAISE EXCEPTION 'withdrawal affected other discipline';
    END IF;
END $$;
ROLLBACK;
