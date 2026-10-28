package com.reality.common.creator.schema;

import com.google.gson.Gson;
import com.reality.core.creator.trigger.*;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class CreatorJsonCompatibilityTest {
    record Sample(Class<?> type,String json) {}
    private static List<String> errors(Throwable error) {
        var result=new ArrayList<String>();
        for(var e=error;e!=null;e=e.getCause())result.add(e.getClass().getName()+": "+e.getMessage());
        return result;
    }
    private static Object decode(Gson gson,Sample sample) { return gson.fromJson(sample.json(),sample.type()); }
    @TestFactory Stream<DynamicTest> frozenBuilderContract() {
        String budget="""
            {"mode":"fixed","scope":"player","unit":"tick","interval":20,"increment":1,"threshold":1,"capacity":2,"cost":1,"initial":1}
            """;
        var samples=List.of(
            new Sample(CanvasTimeBudget.class,budget),
            new Sample(CanvasTimeBudget.class,budget.replace("20","20.5")),
            new Sample(CanvasTimeBudget.class,budget.replace("\"initial\":1","\"initial\":\"1\"")),
            new Sample(CanvasTimeBudget.class,"{}"),
            new Sample(CanvasTimeBudgetBinding.class,"{\"enabled\":true,\"id\":\"test:budget\",\"name\":\"计时\",\"value\":"+budget+"}"),
            new Sample(CanvasTimeBudgetBinding.class,"{\"enabled\":1,\"id\":\"test:budget\",\"name\":\"计时\",\"value\":"+budget+"}"),
            new Sample(CanvasTimeBudget.State.class,"{\"balance\":0.125,\"nextTick\":null,\"time\":20}"),
            new Sample(CanvasTimeBudget.State.class,"{\"balance\":1,\"nextTick\":20.5,\"time\":20}"),
            new Sample(CanvasTimer.class,"{\"timerMode\":\"interval\",\"timeUnit\":\"tick\",\"interval\":20}"),
            new Sample(CanvasTimer.class,"{\"timerMode\":\"interval\",\"timeUnit\":\"tick\",\"interval\":9223372036854775808}"),
            new Sample(CanvasTimeWindow.class,"{\"startTick\":0,\"endTick\":100}"),
            new Sample(CanvasTimeWindow.class,"{\"startTick\":0,\"endTick\":100,\"unknown\":1}"),
            new Sample(CanvasTriggerMounts.Window.class,"{\"enabled\":true,\"startTick\":0,\"endTick\":100}"),
            new Sample(CanvasTriggerMounts.Window.class,"{\"enabled\":\"true\",\"startTick\":0,\"endTick\":100}"),
            new Sample(CanvasTriggerMounts.class,"{}"),
            new Sample(CanvasTriggerMounts.class,"{\"unknown\":{}}"),
            new Sample(CanvasEventProgram.NativeStatus.class,"{\"id\":\"minecraft:speed\",\"duration\":20,\"level\":1,\"enabled\":true,\"presentation\":{\"visible\":true,\"name\":\"速度\",\"description\":\"提示\",\"icon\":\"\"}}"),
            new Sample(CanvasEventProgram.NativeStatus.class,"{\"id\":\"minecraft:speed\",\"duration\":20.1,\"level\":1,\"enabled\":true}"),
            new Sample(CanvasRegion.class,"null"),
            new Sample(CanvasRegion.class,"{\"mode\":\"box\",\"dimension\":\"minecraft:overworld\",\"minX\":null,\"maxX\":1}")
        );
        return java.util.stream.IntStream.range(0,samples.size()).mapToObj(i->DynamicTest.dynamicTest(i+" "+samples.get(i).type().getSimpleName(),()->{
            var sample=samples.get(i);Object expected;
            try { expected=decode(LegacyCreatorJsonFixture.JSON,sample); }
            catch(RuntimeException oldError) {
                var actual=assertThrows(oldError.getClass(),()->decode(CreatorJson.JSON,sample));
                assertEquals(errors(oldError),errors(actual));return;
            }
            var actual=decode(CreatorJson.JSON,sample);
            assertEquals(expected,actual);
            assertEquals(LegacyCreatorJsonFixture.JSON.toJson(expected),CreatorJson.JSON.toJson(actual));
        }));
    }
}
