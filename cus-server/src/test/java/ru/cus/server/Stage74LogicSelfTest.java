package ru.cus.server;

import java.util.*;
import static ru.cus.server.MatchEngine.*;
import static ru.cus.server.BracketEngine.*;

public final class Stage74LogicSelfTest {
    public static void main(String[] args){
        for(int red=0;red<=5;red++){
            var score=validate(Format.OLYMPIC,Stage.MAIN,new Score(red>=3?Result.RED_WIN:Result.BLUE_WIN,red,5-red,Decision.JUDGES,true,null),5);
            MatchService.validateJudges(score,List.of(),5);
            MatchService.validateJudges(score,null,5);
            int r=red;var legacy=java.util.stream.IntStream.rangeClosed(1,5).mapToObj(i->new MatchService.Judge(i,null,null,i<=r?MatchService.Vote.RED:MatchService.Vote.BLUE)).toList();
            MatchService.validateJudges(score,legacy,5);
            try{MatchService.validateJudges(score,legacy.subList(0,4),5);throw new AssertionError("partial judge detail");}catch(ApiException expected){}
        }
        try{validate(Format.ROUND,Stage.MAIN,new Score(Result.DRAW,2,2,Decision.JUDGES,true,null),5);throw new AssertionError("tul draw");}catch(IllegalArgumentException expected){}
        try{validate(Format.OLYMPIC,Stage.MAIN,new Score(Result.RED_WIN,5,0,Decision.JUDGES,true,null),4);throw new AssertionError("sparring remains four");}catch(IllegalArgumentException expected){}
        System.out.println("Stage74LogicSelfTest passed");
    }
}
