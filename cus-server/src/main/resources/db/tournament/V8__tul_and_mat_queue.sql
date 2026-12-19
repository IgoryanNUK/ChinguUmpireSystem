-- Keep old tournament data; tul has five flags and sparring remains four in MatchService.
ALTER TABLE match_results DROP CONSTRAINT match_results_red_score_check;
ALTER TABLE match_results DROP CONSTRAINT match_results_blue_score_check;
DO $$
DECLARE item record; removed integer := 0;
BEGIN
  FOR item IN SELECT conname FROM pg_constraint WHERE conrelid='match_results'::regclass
    AND contype='c' AND pg_get_constraintdef(oid) LIKE '%red_score + blue_score%'
  LOOP
    EXECUTE format('ALTER TABLE match_results DROP CONSTRAINT %I',item.conname);
    removed := removed + 1;
  END LOOP;
  IF removed <> 1 THEN RAISE EXCEPTION 'Expected a single legacy sum-of-votes check'; END IF;
END $$;
ALTER TABLE match_results ADD CONSTRAINT result_red_vote_limit CHECK(red_score BETWEEN 0 AND 5),
  ADD CONSTRAINT result_blue_vote_limit CHECK(blue_score BETWEEN 0 AND 5),
  ADD CONSTRAINT result_total_vote_limit CHECK(red_score+blue_score<=5);
ALTER TABLE mats ADD COLUMN deleted_at timestamptz,
  ADD COLUMN next_match_id uuid REFERENCES matches(id) ON DELETE SET NULL;
