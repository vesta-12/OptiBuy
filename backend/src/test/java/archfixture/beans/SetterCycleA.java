package archfixture.beans;

import org.springframework.beans.factory.annotation.Autowired;

public class SetterCycleA {

    public SetterCycleB b;

    @Autowired
    public void setB(SetterCycleB b) {
        this.b = b;
    }
}
