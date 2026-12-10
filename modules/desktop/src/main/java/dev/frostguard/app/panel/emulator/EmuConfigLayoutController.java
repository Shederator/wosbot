package dev.frostguard.app.panel.emulator;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.frostguard.api.configs.ConfigurationKeyEnum;
import dev.frostguard.api.configs.CaptureMethodEnum;
import dev.frostguard.app.shared.SettingValidators;
import dev.frostguard.app.shared.ValidatedTextFieldBinding;
import dev.frostguard.engine.emulator.EmulatorType;
import dev.frostguard.api.configs.GameVersionEnum;
import dev.frostguard.api.configs.IdleBehaviorEnum;
import dev.frostguard.api.configs.StopBehaviorEnum;
import dev.frostguard.app.panel.emulator.EmulatorAux;
import dev.frostguard.engine.service.ConfigService;
import dev.frostguard.engine.service.ScheduleService;
import dev.frostguard.app.panel.launcher.LauncherLayoutController;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.FileChooser;

/**
 * Controller responsible for the emulator configuration panel.
 * Manages emulator selection, paths, concurrency limits,
 * idle behaviour, auto-start scheduling, and analytics toggles.
 */
public class EmuConfigLayoutController {

	private static final Logger logger = LoggerFactory.getLogger(EmuConfigLayoutController.class);

	/* ── FXML-injected table components ── */

	@FXML
	private TableView<EmulatorAux> tableviewEmulators;

	@FXML
	private TableColumn<EmulatorAux, Boolean> tableColumnActive;

	@FXML
	private TableColumn<EmulatorAux, String> tableColumnEmulatorName;

	@FXML
	private TableColumn<EmulatorAux, String> tableColumnEmulatorPath;

	@FXML
	private TableColumn<EmulatorAux, Void> tableColumnEmulatorAction;

	/* ── FXML-injected settings controls ── */

	@FXML
	private TextField textfieldMaxConcurrentInstances;

	@FXML
	private TextField textfieldMaxIdleTime;

	@FXML
	private Label labelMaxConcurrentInstancesError;

	@FXML
	private Label labelMaxIdleTimeError;

	@FXML
	private ComboBox<GameVersionEnum> comboboxGameRegion;

	@FXML
	private ComboBox<CaptureMethodEnum> comboboxCaptureMethod;

	@FXML
	private Label labelCaptureMethodHint;

	@FXML
	private CheckBox checkboxMuMuIpcTouch;

	@FXML
	private ComboBox<IdleBehaviorEnum> comboboxInactivityPolicy;

	// Changed by pernerch | Date: 2026-07-04 | Why: expose dedicated stop behavior for manual GUI stop.
	@FXML
	private ComboBox<StopBehaviorEnum> comboboxStopBehavior;

	// Changed by pernerch | Date: 2026-07-04 | Why: expose dedicated stop behavior for Telegram stop command.
	@FXML
	private ComboBox<StopBehaviorEnum> comboboxStopBehaviorTelegram;

	@FXML
	private CheckBox checkboxAutoStart;

	@FXML
	private ComboBox<String> comboboxAutoStartMode;

	@FXML
	private TextField textfieldAutoStartMinutes;

	@FXML
	private Label labelAutoStartMinutesError;

	@FXML
	private CheckBox checkboxProfileMaxActiveTimeEnabled;

	@FXML
	private TextField textfieldProfileMaxActiveTimeMinutes;

	@FXML
	private Label labelProfileMaxActiveTimeError;

	@FXML
	private CheckBox checkboxAnalyticsEnabled;

	@FXML
	private CheckBox checkboxHideAnalyticsLogs;

	@FXML
	private CheckBox checkboxDesktopSnapshots;

	@FXML
	private CheckBox checkboxDiagnosticSnapshots;

	/* ── Internal state ── */

	private final FileChooser fileChooser = new FileChooser();
	private final ObservableList<EmulatorAux> emulatorList = FXCollections.observableArrayList();

	/* ────────────────────────────────────────────────
	 *  Lifecycle
	 * ──────────────────────────────────────────────── */

	public void initialize() {
		Map<String, String> globalConfig = ConfigService.obtain().loadGlobalSettings();

		populateEmulatorTable(globalConfig);
		configureTableColumns();
		configureCaptureMethod(globalConfig);
		configureValidatedInstanceSettings(globalConfig);
		attachPersistenceListeners();
		configureGameAndIdleDropdowns(globalConfig);
		configureStopBehaviorDropdowns(globalConfig);
		configureAutoStartSection(globalConfig);
		configureAnalyticsToggles(globalConfig);
		configureDiagnosticSnapshots(globalConfig);
	}

	/* ────────────────────────────────────────────────
	 *  Emulator table setup
	 * ──────────────────────────────────────────────── */

	private void populateEmulatorTable(Map<String, String> globalConfig) {
		String activeEmulatorKey = globalConfig.get(ConfigurationKeyEnum.CURRENT_EMULATOR_STRING.name());

		for (EmulatorType kind : EmulatorType.values()) {
			String resolvedPath = globalConfig.getOrDefault(kind.getConfigKey(), kind.getDefaultPath());
			EmulatorAux entry = new EmulatorAux(kind, resolvedPath);
			entry.setActive(kind.name().equals(activeEmulatorKey));
			emulatorList.add(entry);
		}

		tableviewEmulators.setItems(emulatorList);
	}

	private void configureTableColumns() {
		tableColumnEmulatorName.setCellValueFactory(new PropertyValueFactory<>("name"));
		tableColumnEmulatorPath.setCellValueFactory(new PropertyValueFactory<>("path"));
		tableColumnActive.setCellValueFactory(cell -> cell.getValue().activeProperty());

		attachActiveRadioColumn();
		attachBrowseButtonColumn();
	}

	private void attachActiveRadioColumn() {
		final ToggleGroup radioGroup = new ToggleGroup();

		tableColumnActive.setCellFactory(column -> new TableCell<EmulatorAux, Boolean>() {
			private final RadioButton radio = new RadioButton();
			{
				radio.setToggleGroup(radioGroup);
				radio.setOnAction(evt -> {
					EmulatorAux chosen = getTableView().getItems().get(getIndex());
					emulatorList.forEach(e -> e.setActive(false));
					chosen.setActive(true);
					tableviewEmulators.refresh();
					ScheduleService.obtain().persistEmulatorPath(
							ConfigurationKeyEnum.CURRENT_EMULATOR_STRING.name(),
							chosen.getEmulatorType().name());
					updateCaptureMethodAvailability();
				});
			}

			@Override
			protected void updateItem(Boolean value, boolean empty) {
				super.updateItem(value, empty);
				if (empty) {
					setGraphic(null);
				} else {
					radio.setSelected(Boolean.TRUE.equals(value));
					setGraphic(radio);
				}
			}
		});
	}

	private void configureCaptureMethod(Map<String, String> cfg) {
		checkboxMuMuIpcTouch.setSelected(Boolean.parseBoolean(
				cfg.get(ConfigurationKeyEnum.MUMU_IPC_TOUCH_BOOL.name())));
		checkboxMuMuIpcTouch.setOnAction(event -> {
			boolean selected = checkboxMuMuIpcTouch.isSelected();
			if (!ConfigService.obtain().writeGlobalSetting(
					ConfigurationKeyEnum.MUMU_IPC_TOUCH_BOOL, Boolean.toString(selected))) {
				checkboxMuMuIpcTouch.setSelected(!selected);
				displayError("Touch method could not be saved. Please try again.");
			}
		});
		comboboxCaptureMethod.setItems(FXCollections.observableArrayList(CaptureMethodEnum.values()));
		CaptureMethodEnum saved = CaptureMethodEnum.parse(
				cfg.get(ConfigurationKeyEnum.SCREEN_CAPTURE_METHOD_STRING.name()));
		comboboxCaptureMethod.setValue(saved);
		AtomicReference<CaptureMethodEnum> persisted =
				new AtomicReference<>(saved);
		comboboxCaptureMethod.setOnAction(event -> {
			CaptureMethodEnum selected = comboboxCaptureMethod.getValue();
			if (selected == null || selected == persisted.get()) {
				return;
			}
			if (ConfigService.obtain().writeGlobalSetting(
					ConfigurationKeyEnum.SCREEN_CAPTURE_METHOD_STRING, selected.name())) {
				persisted.set(selected);
			} else {
				comboboxCaptureMethod.setValue(persisted.get());
				displayError("Capture method could not be saved. Please try again.");
			}
		});
		updateCaptureMethodAvailability();
	}

	private void updateCaptureMethodAvailability() {
		boolean mumu = emulatorList.stream()
				.anyMatch(emulator -> emulator.isActive() && emulator.getEmulatorType() == EmulatorType.MUMU);
		boolean supported = mumu && System.getProperty("os.name", "")
				.toLowerCase(Locale.ROOT).startsWith("windows");
		comboboxCaptureMethod.setDisable(!supported);
		checkboxMuMuIpcTouch.setDisable(!supported);
		labelCaptureMethodHint.setText(supported
				? "Applies on the next bot start. MuMu IPC uses ADB if native capture is unavailable."
				: "MuMu IPC requires MuMu on Windows. Other emulators use ADB.");
	}

	private void attachBrowseButtonColumn() {
		tableColumnEmulatorAction.setCellFactory(col -> new TableCell<EmulatorAux, Void>() {
			private final Button browseBtn = new Button("...");
			{
				browseBtn.setOnAction(evt -> {
					EmulatorAux target = getTableView().getItems().get(getIndex());
					File picked = promptForExecutable("Select" + target.getEmulatorType().getExecutableName());

					if (picked == null) {
						return;
					}

					if (!picked.getName().equalsIgnoreCase(target.getEmulatorType().getExecutableName())) {
						displayError("File not valid, please select: " + target.getEmulatorType().getExecutableName());
						return;
					}

					target.setPath(picked.getParent());
					tableviewEmulators.refresh();
					ScheduleService.obtain().persistEmulatorPath(
							target.getEmulatorType().getConfigKey(),
							picked.getParent());
				});
			}

			@Override
			protected void updateItem(Void item, boolean empty) {
				super.updateItem(item, empty);
				setGraphic(empty ? null : browseBtn);
			}
		});
	}

	/* ────────────────────────────────────────────────
	 *  Settings restoration
	 * ──────────────────────────────────────────────── */

	private void configureValidatedInstanceSettings(Map<String, String> cfg) {
		boolean maxActiveTimeOn = Boolean.parseBoolean(
				cfg.getOrDefault(ConfigurationKeyEnum.PROFILE_MAX_ACTIVE_TIME_ENABLED_BOOL.name(),
						ConfigurationKeyEnum.PROFILE_MAX_ACTIVE_TIME_ENABLED_BOOL.getDefaultValue()));
		checkboxProfileMaxActiveTimeEnabled.setSelected(maxActiveTimeOn);

		textfieldProfileMaxActiveTimeMinutes.setDisable(!maxActiveTimeOn);

		bindPositiveInteger(textfieldMaxConcurrentInstances, labelMaxConcurrentInstancesError,
				ConfigurationKeyEnum.MAX_RUNNING_EMULATORS_INT, "Max concurrent instances", cfg, false);
		bindPositiveInteger(textfieldMaxIdleTime, labelMaxIdleTimeError,
				ConfigurationKeyEnum.MAX_IDLE_TIME_INT, "Max idle time", cfg, false);
		bindPositiveInteger(textfieldProfileMaxActiveTimeMinutes, labelProfileMaxActiveTimeError,
				ConfigurationKeyEnum.PROFILE_MAX_ACTIVE_TIME_MINUTES_INT, "Profile active time", cfg, false);
	}

	/* ────────────────────────────────────────────────
	 *  Auto-persist listeners
	 * ──────────────────────────────────────────────── */

	private void attachPersistenceListeners() {
		checkboxProfileMaxActiveTimeEnabled.selectedProperty().addListener((obs, prev, active) -> {
			textfieldProfileMaxActiveTimeMinutes.setDisable(!active);
			ScheduleService.obtain().persistEmulatorPath(
					ConfigurationKeyEnum.PROFILE_MAX_ACTIVE_TIME_ENABLED_BOOL.name(),
					String.valueOf(active));
		});
	}

	private ValidatedTextFieldBinding<Integer> bindPositiveInteger(
			TextField field,
			Label errorLabel,
			ConfigurationKeyEnum key,
			String label,
			Map<String, String> cfg,
			boolean rescheduleAutoStart) {
		if (field.getTextFormatter() == null) {
			field.setTextFormatter(new javafx.scene.control.TextFormatter<>(change ->
					change.getControlNewText().matches("\\d*") ? change : null));
		}
		ValidatedTextFieldBinding<Integer> binding = new ValidatedTextFieldBinding<>(
				field,
				errorLabel,
				SettingValidators.positiveInteger(label),
				String::valueOf,
				value -> {
					ScheduleService.obtain().persistEmulatorPath(key.name(), String.valueOf(value));
					if (rescheduleAutoStart) {
						triggerAutoStartReschedule();
					}
				});
		String fallback = key.getDefaultValue();
		String persisted = cfg.getOrDefault(key.name(), fallback);
		binding.loadPersisted(persisted, fallback, reason -> logger.warn(
				"Invalid persisted setting; key={}, value={}, fallback={}, reason={}",
				key, persisted, fallback, reason));
		return binding;
	}

	/* ────────────────────────────────────────────────
	 *  Game version & idle behaviour dropdowns
	 * ──────────────────────────────────────────────── */

	private void configureGameAndIdleDropdowns(Map<String, String> cfg) {
		// Game version
		comboboxGameRegion.setItems(FXCollections.observableArrayList(GameVersionEnum.values()));
		String savedVersion = cfg.getOrDefault(
				ConfigurationKeyEnum.GAME_VERSION_STRING.name(), GameVersionEnum.GLOBAL.name());
		comboboxGameRegion.setValue(GameVersionEnum.valueOf(savedVersion));

		comboboxGameRegion.setOnAction(evt -> {
			GameVersionEnum picked = comboboxGameRegion.getValue();
			if (picked != null) {
				ScheduleService.obtain().persistEmulatorPath(
						ConfigurationKeyEnum.GAME_VERSION_STRING.name(), picked.name());
			}
		});

		// Idle behaviour
		comboboxInactivityPolicy.setItems(FXCollections.observableArrayList(IdleBehaviorEnum.values()));
		IdleBehaviorEnum savedIdle = IdleBehaviorEnum.fromString(
				cfg.getOrDefault(ConfigurationKeyEnum.IDLE_BEHAVIOR_STRING.name(), "CLOSE_EMULATOR"));
		comboboxInactivityPolicy.setValue(savedIdle);
		updateMaxIdleTimeAvailability(savedIdle);

		comboboxInactivityPolicy.setOnAction(evt -> {
			IdleBehaviorEnum chosenBehavior = comboboxInactivityPolicy.getValue();
			if (chosenBehavior != null) {
				updateMaxIdleTimeAvailability(chosenBehavior);
				ScheduleService.obtain().persistEmulatorPath(
						ConfigurationKeyEnum.IDLE_BEHAVIOR_STRING.name(),
						chosenBehavior.name());
				if (chosenBehavior.shouldSendToBackground()) {
					warnAboutConcurrentInstances();
				}
			}
		});
	}

	private void updateMaxIdleTimeAvailability(IdleBehaviorEnum behavior) {
		textfieldMaxIdleTime.setDisable(!behavior.requiresIdleTimeout());
	}

	private void configureStopBehaviorDropdowns(Map<String, String> cfg) {
		// Changed by pernerch | Date: 2026-07-04 | Why: persist independent stop policies for GUI and Telegram stop flows.
		comboboxStopBehavior.setItems(FXCollections.observableArrayList(StopBehaviorEnum.values()));
		StopBehaviorEnum savedStopBehavior = StopBehaviorEnum.parse(
				cfg.getOrDefault(
						ConfigurationKeyEnum.STOP_BEHAVIOR_STRING.name(),
						ConfigurationKeyEnum.STOP_BEHAVIOR_STRING.getDefaultValue()));
		comboboxStopBehavior.setValue(savedStopBehavior);

		comboboxStopBehavior.setOnAction(evt -> {
			StopBehaviorEnum selected = comboboxStopBehavior.getValue();
			if (selected != null) {
				ScheduleService.obtain().persistEmulatorPath(
						ConfigurationKeyEnum.STOP_BEHAVIOR_STRING.name(),
						selected.name());
			}
		});

		comboboxStopBehaviorTelegram.setItems(FXCollections.observableArrayList(StopBehaviorEnum.values()));
		StopBehaviorEnum savedTelegramStopBehavior = StopBehaviorEnum.parse(
				cfg.getOrDefault(
						ConfigurationKeyEnum.STOP_BEHAVIOR_TELEGRAM_STRING.name(),
						ConfigurationKeyEnum.STOP_BEHAVIOR_TELEGRAM_STRING.getDefaultValue()));
		comboboxStopBehaviorTelegram.setValue(savedTelegramStopBehavior);

		comboboxStopBehaviorTelegram.setOnAction(evt -> {
			StopBehaviorEnum selected = comboboxStopBehaviorTelegram.getValue();
			if (selected != null) {
				ScheduleService.obtain().persistEmulatorPath(
						ConfigurationKeyEnum.STOP_BEHAVIOR_TELEGRAM_STRING.name(),
						selected.name());
			}
		});
	}

	/* ────────────────────────────────────────────────
	 *  Auto-start scheduling section
	 * ──────────────────────────────────────────────── */

	private void configureAutoStartSection(Map<String, String> cfg) {
		boolean enabled = Boolean.parseBoolean(
				cfg.getOrDefault(ConfigurationKeyEnum.AUTO_START_ENABLED_BOOL.name(), "false"));
		checkboxAutoStart.setSelected(enabled);

		bindPositiveInteger(textfieldAutoStartMinutes, labelAutoStartMinutesError,
				ConfigurationKeyEnum.AUTO_START_DELAY_MINUTES_INT, "Auto-start delay", cfg, true);
		textfieldAutoStartMinutes.disableProperty().bind(checkboxAutoStart.selectedProperty().not());

		// Mode dropdown
		comboboxAutoStartMode.setItems(FXCollections.observableArrayList("Continuous", "Startup Only"));
		String savedMode = cfg.getOrDefault(
				ConfigurationKeyEnum.AUTO_START_MODE_STRING.name(), "Continuous");
		if (!comboboxAutoStartMode.getItems().contains(savedMode)) {
			savedMode = "Continuous";
		}
		comboboxAutoStartMode.setValue(savedMode);

		// Persist + reschedule on changes
		checkboxAutoStart.selectedProperty().addListener((obs, prev, now) -> {
			ScheduleService.obtain().persistEmulatorPath(
					ConfigurationKeyEnum.AUTO_START_ENABLED_BOOL.name(), String.valueOf(now));
			triggerAutoStartReschedule();
		});

		comboboxAutoStartMode.setOnAction(evt -> {
			String mode = comboboxAutoStartMode.getValue();
			if (mode != null) {
				ScheduleService.obtain().persistEmulatorPath(
						ConfigurationKeyEnum.AUTO_START_MODE_STRING.name(), mode);
				triggerAutoStartReschedule();
			}
		});
	}

	private void triggerAutoStartReschedule() {
		LauncherLayoutController launcher = LauncherLayoutController.getInstance();
		if (launcher != null) {
			javafx.application.Platform.runLater(launcher::scheduleAutoStart);
		}
	}

	/* ────────────────────────────────────────────────
	 *  Analytics toggles
	 * ──────────────────────────────────────────────── */

	private void configureAnalyticsToggles(Map<String, String> cfg) {
		boolean analyticsOn = Boolean.parseBoolean(
				cfg.getOrDefault(ConfigurationKeyEnum.ANALYTICS_ENABLED_BOOL.name(),
						ConfigurationKeyEnum.ANALYTICS_ENABLED_BOOL.getDefaultValue()));
		checkboxAnalyticsEnabled.setSelected(analyticsOn);

		checkboxAnalyticsEnabled.selectedProperty().addListener((obs, prev, now) ->
			ConfigService.obtain().writeGlobalSetting(
					ConfigurationKeyEnum.ANALYTICS_ENABLED_BOOL, String.valueOf(now)));

		boolean hideLogs = Boolean.parseBoolean(
				cfg.getOrDefault(ConfigurationKeyEnum.HIDE_ANALYTICS_LOGS_BOOL.name(),
						ConfigurationKeyEnum.HIDE_ANALYTICS_LOGS_BOOL.getDefaultValue()));
		checkboxHideAnalyticsLogs.setSelected(hideLogs);

		checkboxHideAnalyticsLogs.selectedProperty().addListener((obs, prev, now) ->
			ConfigService.obtain().writeGlobalSetting(
					ConfigurationKeyEnum.HIDE_ANALYTICS_LOGS_BOOL, String.valueOf(now)));
	}

	private void configureDiagnosticSnapshots(Map<String, String> cfg) {
		boolean diagnosticSnapshotsEnabled = Boolean.parseBoolean(cfg.getOrDefault(
				ConfigurationKeyEnum.MISSING_TEMPLATE_SNAPSHOT_ENABLED_BOOL.name(),
				ConfigurationKeyEnum.MISSING_TEMPLATE_SNAPSHOT_ENABLED_BOOL.getDefaultValue()));
		boolean desktopSnapshotsEnabled = Boolean.parseBoolean(cfg.getOrDefault(
				ConfigurationKeyEnum.DESKTOP_SNAPSHOT_ENABLED_BOOL.name(),
				ConfigurationKeyEnum.DESKTOP_SNAPSHOT_ENABLED_BOOL.getDefaultValue()));
		checkboxDiagnosticSnapshots.setSelected(diagnosticSnapshotsEnabled);
		checkboxDesktopSnapshots.setSelected(diagnosticSnapshotsEnabled && desktopSnapshotsEnabled);
		checkboxDesktopSnapshots.setDisable(!diagnosticSnapshotsEnabled);
		checkboxDesktopSnapshots.selectedProperty().addListener((obs, prev, now) ->
				ConfigService.obtain().writeGlobalSetting(
						ConfigurationKeyEnum.DESKTOP_SNAPSHOT_ENABLED_BOOL, String.valueOf(now)));

		checkboxDiagnosticSnapshots.selectedProperty().addListener((obs, prev, now) ->
				{
					ConfigService.obtain().writeGlobalSetting(
							ConfigurationKeyEnum.MISSING_TEMPLATE_SNAPSHOT_ENABLED_BOOL, String.valueOf(now));
					checkboxDesktopSnapshots.setDisable(!now);
					if (!now) {
						checkboxDesktopSnapshots.setSelected(false);
					}
				});

		if (!diagnosticSnapshotsEnabled && desktopSnapshotsEnabled) {
			ConfigService.obtain().writeGlobalSetting(
					ConfigurationKeyEnum.DESKTOP_SNAPSHOT_ENABLED_BOOL, "false");
		}
	}

	/* ────────────────────────────────────────────────
	 *  Utility dialogs
	 * ──────────────────────────────────────────────── */

	private File promptForExecutable(String dialogTitle) {
		fileChooser.setTitle(dialogTitle);
		fileChooser.getExtensionFilters().clear();
		fileChooser.getExtensionFilters().add(
				new FileChooser.ExtensionFilter("Executable Files", "*.exe"));
		return fileChooser.showOpenDialog(null);
	}

	private void warnAboutConcurrentInstances() {
		int instanceLimit = 1;
		try {
			instanceLimit = Integer.parseInt(textfieldMaxConcurrentInstances.getText());
		} catch (NumberFormatException ignored) {
			// fall back to 1 when the field contains non-numeric text
		}

		Alert warning = new Alert(Alert.AlertType.WARNING);
		warning.setTitle("Important: Concurrent Instance Requirement");
		warning.setHeaderText("Close Game Option Selected");
		warning.setContentText(
				"You have selected 'Close Game' behavior which keeps emulators running during idle periods.\n\n"
				+ "IMPORTANT: Make sure you have enough concurrent emulator instances (" + instanceLimit + ") "
				+ "to handle all your active profiles simultaneously. If you have more profiles than concurrent "
				+ "instances, some profiles won't be able to run.\n\n"
				+ "Consider:\n"
				+ "• Increasing 'Max Concurrent Instances' if needed\n"
				+ "• Using 'Close Emulator' if you have limited system resources");
		warning.showAndWait();
	}

	private void displayError(String detail) {
		Alert errorAlert = new Alert(Alert.AlertType.ERROR);
		errorAlert.setTitle("Error");
		errorAlert.setHeaderText(null);
		errorAlert.setContentText(detail);
		errorAlert.showAndWait();
	}

}
