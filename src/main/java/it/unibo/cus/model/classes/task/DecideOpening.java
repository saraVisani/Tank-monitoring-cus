package it.unibo.cus.model.classes.task;

import it.unibo.cus.model.api.Task;
import it.unibo.cus.model.classes.State;
import it.unibo.cus.model.classes.Timer;
import it.unibo.cus.model.enums.ProblemsState;
import it.unibo.cus.model.enums.WorkMode;

public class DecideOpening implements Task {
    private final float l1 = (float) 15.5, l2 = (float) 20.5;
    private final long t1 = 10000;
    private boolean open = false;
    private final Timer timer = new Timer("measureTimer", t1, () -> open = true);

    @Override
    public void tick() {
        timer.update();
        float waterLevel = State.getWaterLevel();
        if(waterLevel > l2){
            open = true;
            State.setValveObj(100);
        } else {
            if(waterLevel > l1){
                if(open){
                    State.setValveObj(50);
                } else {
                    if(!timer.isRunning()){
                        timer.start();
                    }
                }
            } else {
                State.setValveObj(0);
                open = false;
                timer.stop();
                timer.reset();
            }
        }
    }

    @Override
    public boolean guard() {
        State.SystemState snapshot = State.getSystemState();
        if(timer.isRunning() && snapshot.workMode() != WorkMode.AUTOMATIC){
            timer.stop();
            timer.reset();
            open = false;
        }
        return snapshot.workMode() == WorkMode.AUTOMATIC && snapshot.problemsState() != ProblemsState.UNCONNECTED
                && snapshot.problemsState() != ProblemsState.UNCON_NOT_AVAIL;
    }

}
