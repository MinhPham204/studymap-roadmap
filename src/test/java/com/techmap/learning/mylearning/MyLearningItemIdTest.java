package com.techmap.learning.mylearning;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
class MyLearningItemIdTest {
    private String id(String user,String resource,String allocation) {return MyLearningItemId.of(user,"roadmap","node",MyLearningTargetType.RESOURCE,resource,allocation);}
    @Test void deterministicAndTrimOnly() {assertEquals(id("u"," https://a/x ",null),id("u","https://a/x",""));assertEquals(64,id("u","https://a/x",null).length());}
    @Test void userResourceAllocationAreDistinct() {var base=id("u","https://a/x",null);assertNotEquals(base,id("other","https://a/x",null));assertNotEquals(base,id("u","https://a/y",null));assertNotEquals(base,id("u","https://a/x","alloc1"));assertNotEquals(id("u","https://a/x","alloc1"),id("u","https://a/x","alloc2"));}
    @Test void nodeAndResourceAreDistinct() {assertNotEquals(MyLearningItemId.of("u","r","n",MyLearningTargetType.NODE,null,null),MyLearningItemId.of("u","r","n",MyLearningTargetType.RESOURCE,null,null));}
}
