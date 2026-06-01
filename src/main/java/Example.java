import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;


@Entity
class UniversityPerson {

    @Id
    @GeneratedValue
    private Integer id;

    private String name;

    public UniversityPerson() {}

    public UniversityPerson(String name) {
        this.name = name;
    }

    public Integer getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}
@Entity
class Student extends UniversityPerson {

    private String major;

    @ManyToMany
    private List<Course> courses = new ArrayList<>();

    public Student() {}

    public Student(String name, String major) {
        super(name);
        this.major = major;
    }

    public void enroll(Course course) {
        courses.add(course);
    }

    public String getMajor() {
        return major;
    }

    public List<Course> getCourses() {
        return courses;
    }
}

@Entity
class Professor extends UniversityPerson {

    private String department;

    public Professor() {}

    public Professor(String name, String department) {
        super(name);
        this.department = department;
    }

    public String getDepartment() {
        return department;
    }
}

@Entity
class Course {

    @Id
    @GeneratedValue
    private Integer id;

    private String title;

    public Course() {}

    public Course(String title) {
        this.title = title;
    }

    public Integer getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }
}

class UniversityApp {

    public static void main(String[] args) {

        System.out.println("\nSTART UNIVERSITY ORM DEMO\n");

        try {
            Connection connection = DriverManager.getConnection(
                    "jdbc:h2:mem:universitydb;DB_CLOSE_DELAY=-1"
            );

            EntityManager em = new EntityManager(connection);

            em.createSchema(
                    UniversityPerson.class,
                    Student.class,
                    Professor.class,
                    Course.class
            );

            Course databases = new Course("Databases");
            Course oop = new Course("Object-Oriented Programming");

            Student alice = new Student("Alice", "Computer Science");
            alice.enroll(databases);
            alice.enroll(oop);

            Professor prof = new Professor("Dr. Smith", "Computer Science");

            em.save(alice);
            em.save(prof);

            System.out.println("Objects saved successfully\n");

            System.out.println("Generated student id: " + alice.getId());

            Student found = em.find(Student.class, alice.getId());

            System.out.println("Found student: " + found.getName());
            System.out.println("Major: " + found.getMajor());

            for (Course c : found.getCourses()) {
                System.out.println("Course: " + c.getTitle());
            }
        }catch(Exception e){
            e.printStackTrace();
        }
    }
}