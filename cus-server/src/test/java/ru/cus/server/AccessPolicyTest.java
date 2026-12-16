package ru.cus.server;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.cus.server.AccessPolicy.*;

class AccessPolicyTest {
    @Test void secretaryHasAllScopes(){
        for(var scope:Scope.values()) authorize(Role.SECRETARY,scope,null,null);
    }
    @Test void chiefCannotUseSecretaryOperations(){
        for(var scope:Scope.values())if(scope!=Scope.SECRETARY)authorize(Role.CHIEF_JUDGE,scope,null,null);
        assertThrows(ApiException.class,()->authorize(Role.CHIEF_JUDGE,Scope.SECRETARY,null,null));
    }
    @Test void arbiterRequiresOwnMat(){
        UUID own=UUID.randomUUID(),other=UUID.randomUUID();
        for(var scope:List.of(Scope.MAT,Scope.BRACKET,Scope.LIST)){
            authorize(Role.ARBITER,scope,own,own);
            assertThrows(ApiException.class,()->authorize(Role.ARBITER,scope,own,other));
            assertThrows(ApiException.class,()->authorize(Role.ARBITER,scope,own,null));
            assertThrows(ApiException.class,()->authorize(Role.ARBITER,scope,null,null));
        }
        authorize(Role.ARBITER,Scope.AUTHENTICATED,null,null);
        for(var scope:List.of(Scope.CHIEF,Scope.SECRETARY))assertThrows(ApiException.class,()->authorize(Role.ARBITER,scope,own,own));
    }
    @Test void accessCodeAndTokenFormat(){
        for(int i=0;i<1000;i++){
            String code=AccessService.newCode();
            assertTrue(code.matches("[0-9]{6}"));
            assertEquals(code,AccessService.normalizeCode(" "+code+" "));
        }
        assertEquals("000042",AccessService.normalizeCode("000042"));
        for(String invalid:List.of("123","1234567","123-456","abcdef","１２３４５６"))
            assertEquals(null,AccessService.normalizeCode(invalid));
        assertEquals(null,AccessService.normalizeCode(null));
        var candidates=List.of("123456","123456","000042").iterator();
        assertEquals("000042",AccessService.uniqueCode(candidates::next,"123456"::equals));
        assertThrows(ApiException.class,()->AccessService.uniqueCode(()->"123456",c->true));
        assertTrue(!Passwords.token().equals(Passwords.token()));
    }
}
