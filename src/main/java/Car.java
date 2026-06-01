@Entity
public class Car {

    @Id
    @GeneratedValue
    private Integer id;

    private String model;

    @ManyToOne
    private Person person;

    public Car() {
    }

    public Car(String model) {
        this.model = model;
    }

    public Integer getId() {
        return id;
    }

    public String getModel() {
        return model;
    }

    public Person getPerson() {
        return person;
    }

    public void setPerson(Person person) {
        this.person = person;
    }
}