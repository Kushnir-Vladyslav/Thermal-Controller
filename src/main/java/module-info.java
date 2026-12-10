module com.termocontrol {
    requires javafx.controls;
    requires javafx.fxml;

    requires org.controlsfx.controls;

    requires com.google.gson;
    requires java.desktop;
    requires com.fazecast.jSerialComm;

    opens com.termocontrol to javafx.fxml, com.google.gson;

    exports com.termocontrol;

}