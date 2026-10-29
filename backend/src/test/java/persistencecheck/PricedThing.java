package persistencecheck;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import kz.optibuy.shared.money.Money;

/**
 * Test-only entity that proves {@link Money} can be mapped as an embeddable record. It lives outside
 * the {@code kz.optibuy} package on purpose: the application scans that package for entities and
 * must never see this one (its table exists only inside {@code MoneyPersistenceTests}).
 */
@Entity
@Table(name = "money_check_thing")
public class PricedThing {

    @Id
    Long id;

    @Embedded
    Money price;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "amount", column = @Column(name = "deposit_amount")),
            @AttributeOverride(name = "currency", column = @Column(name = "deposit_currency"))
    })
    Money deposit;

    protected PricedThing() {
    }

    public PricedThing(Long id, Money price, Money deposit) {
        this.id = id;
        this.price = price;
        this.deposit = deposit;
    }

    public Money price() {
        return price;
    }

    public Money deposit() {
        return deposit;
    }
}
