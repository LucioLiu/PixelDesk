package home.desk.clock;

public class TaskEventsTest {
    private static void expect(int expected,int actual){
        if(expected!=actual)throw new AssertionError("Expected "+expected+", got "+actual);
    }

    public static void main(String[] args){
        TaskEvents host=new TaskEvents();
        host.finished("a","first",false);
        host.waitFor("b");
        expect(TaskEvents.NONE,host.finishSnapshot());
        host.finished("a","first",false);
        host.waitFor("b");
        expect(TaskEvents.NONE,host.finishSnapshot());

        host.finished("a","second",false);
        expect(TaskEvents.DONE,host.finishSnapshot());
        host.finished("c","first",true);
        expect(TaskEvents.FAILED,host.finishSnapshot());
        host.waitFor("b"); // Returned after falling outside the capped live list.
        expect(TaskEvents.NONE,host.finishSnapshot());
        host.clearWait("b");
        host.waitFor("b");
        host.finished("a","third",false);
        host.finished("c","second",true);
        expect(TaskEvents.WAIT,host.finishSnapshot());
        expect(TaskEvents.NONE,host.finishSnapshot());

        host.reconnect();
        host.waitFor("d");
        host.finished("a","fourth",false);
        expect(TaskEvents.NONE,host.finishSnapshot());
        host.waitFor("d");
        host.finished("a","fourth",false);
        expect(TaskEvents.NONE,host.finishSnapshot());
        host.finished("a","fifth",false);
        expect(TaskEvents.DONE,host.finishSnapshot());
        TaskEvents another=new TaskEvents();
        expect(TaskEvents.NONE,another.finishSnapshot());
        another.finished("a","fifth",false);
        expect(TaskEvents.DONE,another.finishSnapshot());
    }
}
