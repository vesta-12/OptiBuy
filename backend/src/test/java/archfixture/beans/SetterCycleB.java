package archfixture.beans;

import org.springframework.beans.factory.annotation.Autowired;

public class SetterCycleB {

    public SetterCycleA a;

    @Autowired
    public void setA(SetterCycleA a) {
        this.a = a;
    }
}
