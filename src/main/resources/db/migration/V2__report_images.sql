CREATE TABLE report_images (
    report_id bigint NOT NULL,
    file_name varchar(40) NOT NULL,
    PRIMARY KEY (report_id, file_name),
    CONSTRAINT fk_report_images_report FOREIGN KEY (report_id) REFERENCES reports (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
