import java.sql.Connection;
import java.sql.DriverManager;

public class Main {

    public static void main(String[] args) {

        try {
            Connection connection = DriverManager.getConnection(
                    "jdbc:h2:mem:customormdb;DB_CLOSE_DELAY=-1"
            );

            EntityManager em = new EntityManager(connection);

            System.out.println("DATABASE CONNECTION CREATED\n");

            em.createSchema(Person.class, Car.class);

            System.out.println("DATABASE TABLES GENERATED\n");

            Person p = new Person("Alice");

            p.addCar(new Car("BMW"));
            p.addCar(new Car("Audi"));

            System.out.println("Person object with Cars created\n");

            em.save(p);

            System.out.println("Person with cars saved in database\n");

            Person found = em.find(Person.class, p.getId());

            System.out.println("Found Person: " + found.getName());
            System.out.println("Has cars: " + found.getCars().size());

            for (Car c : found.getCars()) {
                System.out.println("Car: " + c.getModel());
            }

            connection.close();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}