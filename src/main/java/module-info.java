module com.termocontrol {
    requires javafx.controls;
    requires javafx.fxml;

    requires org.controlsfx.controls;

    opens com.termocontrol to javafx.fxml;
    exports com.termocontrol;
}