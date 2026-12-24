-- F-MON-05 : canal Wi-Fi au moment de la sonde (Android seulement).
alter table signaltrack.line_probe add column wifi_channel smallint check (wifi_channel between 1 and 233);
