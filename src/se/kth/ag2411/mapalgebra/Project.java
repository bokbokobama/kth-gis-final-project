package se.kth.ag2411.mapalgebra;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoublePredicate;

public class Project {
    private static final int MAP_SCALE = 3;
    private static final int DEFAULT_INFLUENCE_RADIUS_PIXELS = 50;
    private static final int MAX_INFLUENCE_RADIUS_PIXELS = 250;
    static final double MIN_TEMPERATURE_CELSIUS = -10;
    static final double MAX_TEMPERATURE_CELSIUS = 20;
    private static final int DEFAULT_POPULATION_IMPORTANCE = 60;
    private static final int DEFAULT_WATER_IMPORTANCE = -40;
    private static final int DEFAULT_RAINFALL_IMPORTANCE = -25;
    private static final int DEFAULT_TEMPERATURE_IMPORTANCE = 45;
    private static final int DEFAULT_SLOPE_IMPORTANCE = -30;
    private static final int DEFAULT_TREE_COVER_IMPORTANCE = 0;
    private static final int DEFAULT_CITY_IMPORTANCE = -30;
    private static final int DEFAULT_CITY_THRESHOLD = 500;
    private static final int POPULATION_NEIGHBORHOOD_RADIUS = 6;
    private static final int DEFAULT_LOW_TEMPERATURE_TARGET = 400;
    private static final int DEFAULT_HIGH_TEMPERATURE_TARGET = 800;
    private static final Color BACKGROUND = new Color(31, 35, 40);
    private static final Color SURFACE = new Color(39, 44, 51);
    private static final Color ALT_SURFACE = new Color(47, 53, 61);
    private static final Color FOREGROUND = new Color(230, 233, 237);
    private static final Color MUTED_FOREGROUND = new Color(161, 169, 178);
    private static final Color BORDER = new Color(68, 76, 86);
    static {
        applyDarkLookAndFeelDefaults();
    }

    private final JFrame frame = new JFrame("Location Suitability");
    private final LayerStack layerStack = new LayerStack();
    private final MapPanel mapPanel = new MapPanel(null, MAP_SCALE);
    private BufferedImage mapOverlay;
    private final JLabel status = new JLabel("Adjust the fixed criteria to explore suitable locations.");
    private final JPanel suitabilityCriteriaPanel = new JPanel();
    private final List<PredefinedCriterion> predefinedCriteria = new ArrayList<>();
    private final List<FixedCriterionControl> fixedCriterionControls = new ArrayList<>();

    private LegendPanel legendPanel;
    private JLabel suitabilitySummary;
    private JButton calculateSuitabilityButton;
    private LayerStack.Entry suitabilityScoreEntry;
    private LayerStack.Entry suitabilityHotspotEntry;
    private Layer landDomain;
    private int selectedLayerIndex = -1;

    static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new Project().show());
    }

    private static void applyDarkLookAndFeelDefaults() {
        UIManager.put("control", SURFACE);
        UIManager.put("Panel.background", SURFACE);
        UIManager.put("Label.foreground", FOREGROUND);
        UIManager.put("Button.background", ALT_SURFACE);
        UIManager.put("Button.foreground", FOREGROUND);
        UIManager.put("CheckBox.background", SURFACE);
        UIManager.put("CheckBox.foreground", FOREGROUND);
        UIManager.put("ScrollPane.background", SURFACE);
        UIManager.put("Viewport.background", SURFACE);
        UIManager.put("Separator.foreground", BORDER);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.messageForeground", FOREGROUND);
        UIManager.put("ToolTip.background", ALT_SURFACE);
        UIManager.put("ToolTip.foreground", FOREGROUND);
    }

    private void show() {
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(900, 600));
        try {
            mapOverlay = ImageIO.read(new File("data/overlay.png"));
            if (mapOverlay == null) {
                status.setText("Unable to read map overlay image: data/overlay.png");
            }
        } catch (IOException exception) {
            status.setText("Unable to load map overlay image: " + exception.getMessage());
        }
        try {
            loadPredefinedCriteria();
        } catch (RuntimeException exception) {
            status.setText("Unable to load predefined raster criteria: " + exception.getMessage());
        }

        mapPanel.setBackground(BACKGROUND);
        mapPanel.setPreferredSize(new Dimension(720, 600));
        JScrollPane mapScrollPane = new JScrollPane(mapPanel);
        mapScrollPane.getViewport().setBackground(mapPanel.getBackground());
        mapScrollPane.setBorder(BorderFactory.createEmptyBorder());

        JPanel sidebar = createSidebar();
        sidebar.setPreferredSize(new Dimension(350, 700));
        sidebar.setMinimumSize(new Dimension(220, 300));
        sidebar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, BORDER),
                BorderFactory.createEmptyBorder(0, 15, 0, 15)));
        JScrollPane sidebarScrollPane = new JScrollPane(sidebar);
        sidebarScrollPane.getViewport().setBackground(SURFACE);
        sidebarScrollPane.setBorder(BorderFactory.createEmptyBorder());
        sidebarScrollPane.setMinimumSize(new Dimension(220, 300));
        sidebarScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        JSplitPane workspace = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, mapScrollPane, sidebarScrollPane);
        workspace.setResizeWeight(0.74);
        workspace.setDividerSize(7);
        workspace.setBorder(BorderFactory.createEmptyBorder());

        status.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        status.setForeground(MUTED_FOREGROUND);
        frame.getContentPane().setBackground(BACKGROUND);
        frame.add(workspace, BorderLayout.CENTER);
        frame.add(status, BorderLayout.SOUTH);
        frame.setSize(1180, 800);
        frame.setLocationByPlatform(true);
        frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        frame.setVisible(true);
        updateView();
        if (!predefinedCriteria.isEmpty() && hasFixedCriterionImportance()) {
            calculateSuitability();
        }
        SwingUtilities.invokeLater(mapPanel::fitToViewport);
    }

    private void loadPredefinedCriteria() {
        landDomain = landDomainFromMask(new Layer("Land Mask", "data/mask.bmp"));
        Layer seaMask = new Layer("Sea", "data/sweden_sea.bmp");
        Layer lakesMask = new Layer("Lakes", "data/sweden_lakes.bmp");
        Layer waterMask = combineWaterMasks(seaMask, lakesMask);
        Layer terrain = new Layer("Elevation", "data/sweden_elev.bmp");
        clipBelowSeaLevel(terrain);
        clipBlackElevationCells(terrain);
        Layer populationSource = new Layer("Population Density", "data/sweden_pop.bmp");
        maskToDomain(populationSource, landDomain);
        Layer population = populationSource.focalMean(POPULATION_NEIGHBORHOOD_RADIUS,
                "Population Density");
        addDirectionalPredefinedCriterion("Population Density", population, false,
                DEFAULT_POPULATION_IMPORTANCE);
        addDirectionalPredefinedCriterion("Distance from Water",
                distanceFromFeature(waterMask, value -> value > 0, landDomain, "Distance from Water"), true,
                DEFAULT_WATER_IMPORTANCE);
        addDirectionalPredefinedCriterion("Rainfall",
                new Layer("Rainfall", "data/sweden_rain.bmp"), false,
                DEFAULT_RAINFALL_IMPORTANCE);
        addDirectionalPredefinedCriterion("Tree Cover",
                new Layer("Tree Cover", "data/sweden_treecover.bmp"), false,
                DEFAULT_TREE_COVER_IMPORTANCE, true);

        Layer lowTemperature = new Layer("Low Temperature", "data/sweden_temp_low_neg10_20.bmp",
                MIN_TEMPERATURE_CELSIUS, MAX_TEMPERATURE_CELSIUS);
        Layer highTemperature = new Layer("High Temperature", "data/sweden_temp_high_neg10_20.bmp",
                MIN_TEMPERATURE_CELSIUS, MAX_TEMPERATURE_CELSIUS);
        addPairedPredefinedCriterion("Temperature", lowTemperature, highTemperature,
                DEFAULT_TEMPERATURE_IMPORTANCE, DEFAULT_LOW_TEMPERATURE_TARGET,
                DEFAULT_HIGH_TEMPERATURE_TARGET, MIN_TEMPERATURE_CELSIUS, MAX_TEMPERATURE_CELSIUS);
        Layer[] slope = terrain.slopeDirectionAndMagnitude("Slope Direction", "Slope Magnitude");
        addDirectionalPredefinedCriterion("Slope", slope[1], false, DEFAULT_SLOPE_IMPORTANCE);
        double initialCityThreshold = rasterValueAt(populationSource, DEFAULT_CITY_THRESHOLD);
        Layer cityDistance = distanceFromPopulationAboveThreshold(populationSource, initialCityThreshold,
                landDomain, "Distance from City");
        addCityCriterion(cityDistance, populationSource);
    }

    static Layer combineWaterMasks(Layer seaMask, Layer lakesMask) {
        if (seaMask == null || lakesMask == null
                || seaMask.nRows != lakesMask.nRows || seaMask.nCols != lakesMask.nCols
                || Double.compare(seaMask.resolution, lakesMask.resolution) != 0
                || seaMask.origin.length < 2 || lakesMask.origin.length < 2
                || Double.compare(seaMask.origin[0], lakesMask.origin[0]) != 0
                || Double.compare(seaMask.origin[1], lakesMask.origin[1]) != 0) {
            throw new IllegalArgumentException("Sea and lake masks must use the same raster grid.");
        }
        Layer water = new Layer("Water", seaMask.nRows, seaMask.nCols, seaMask.origin.clone(),
                seaMask.resolution, seaMask.nullValue);
        for (int i = 0; i < water.values.length; i++) {
            double sea = seaMask.values[i];
            double lake = lakesMask.values[i];
            boolean validSea = sea != seaMask.nullValue && Double.isFinite(sea);
            boolean validLake = lake != lakesMask.nullValue && Double.isFinite(lake);
            if ((validSea && sea > 0) || (validLake && lake > 0)) {
                water.values[i] = 255;
            } else if (validSea || validLake) {
                water.values[i] = 0;
            } else {
                water.values[i] = water.nullValue;
            }
        }
        water.refreshRange();
        return water;
    }

    static Layer landDomainFromMask(Layer mask) {
        if (mask == null || mask.values == null || mask.nRows <= 0 || mask.nCols <= 0
                || mask.values.length != (long) mask.nRows * mask.nCols
                || mask.origin == null || mask.origin.length < 2) {
            throw new IllegalArgumentException("A valid land mask is required to create a land domain.");
        }
        Layer domain = new Layer("Land Domain", mask.nRows, mask.nCols, mask.origin.clone(),
                mask.resolution, mask.nullValue);
        for (int i = 0; i < mask.values.length; i++) {
            double value = mask.values[i];
            domain.values[i] = value != mask.nullValue && Double.isFinite(value) && value > 0
                    ? 1 : domain.nullValue;
        }
        domain.refreshRange();
        return domain;
    }

    private Layer distanceFromFeature(Layer source, DoublePredicate feature, Layer domain, String name) {
        Layer distance = source.distanceToMatching(feature, name);
        return maskToDomain(distance, domain);
    }

    static Layer distanceFromPopulationAboveThreshold(Layer population, double threshold,
                                                      Layer domain, String name) {
        if (population == null || !Double.isFinite(threshold)) {
            throw new IllegalArgumentException("Population raster and a finite city threshold are required.");
        }
        Layer distance = population.distanceToMatching(value -> value > threshold, name);
        if (domain == null) {
            return distance;
        }
        if (domain.values == null || domain.values.length != (long) domain.nRows * domain.nCols
                || population.nRows != domain.nRows || population.nCols != domain.nCols
                || Double.compare(population.resolution, domain.resolution) != 0
                || population.origin == null || domain.origin == null
                || population.origin.length < 2 || domain.origin.length < 2
                || Double.compare(population.origin[0], domain.origin[0]) != 0
                || Double.compare(population.origin[1], domain.origin[1]) != 0) {
            throw new IllegalArgumentException("Population and land-domain rasters must use the same grid.");
        }
        return maskToDomain(distance, domain);
    }

    private static Layer maskToDomain(Layer layer, Layer domain) {
        for (int i = 0; i < layer.values.length; i++) {
            double domainValue = domain.values[i];
            if (domainValue == domain.nullValue || !Double.isFinite(domainValue)) {
                layer.values[i] = layer.nullValue;
            }
        }
        layer.refreshRange();
        return layer;
    }

    static Layer clipBelowSeaLevel(Layer layer) {
        if (layer == null || layer.values == null) {
            throw new IllegalArgumentException("An elevation raster is required.");
        }
        for (int i = 0; i < layer.values.length; i++) {
            if (layer.values[i] != layer.nullValue && Double.isFinite(layer.values[i])
                    && layer.values[i] < 0) {
                layer.values[i] = layer.nullValue;
            }
        }
        layer.refreshRange();
        return layer;
    }

    static Layer clipBlackElevationCells(Layer layer) {
        if (layer == null || layer.values == null) {
            throw new IllegalArgumentException("An elevation raster is required.");
        }
        for (int i = 0; i < layer.values.length; i++) {
            if (layer.values[i] == 0) {
                layer.values[i] = layer.nullValue;
            }
        }
        layer.refreshRange();
        return layer;
    }

    private static double rasterValueAt(Layer layer, int sliderValue) {
        double minimum = layer.getMinimumValue();
        double maximum = layer.getMaximumValue();
        if (Double.isNaN(minimum) || Double.isNaN(maximum)) {
            return 0;
        }
        double fraction = sliderValue / 1000.0;
        return minimum * (1 - fraction) + maximum * fraction;
    }

    private void addPredefinedCriterion(String name, Layer layer, boolean radiusAdjustable,
                                        int defaultImportance) {
        LayerStack.Entry entry = layerStack.add(layer);
        entry.setVisible(false);
        predefinedCriteria.add(new PredefinedCriterion(name, entry, null, radiusAdjustable, false,
                false, null, defaultImportance, 500, 350, 650, Double.NaN, Double.NaN));
    }

    private void addDirectionalPredefinedCriterion(String name, Layer layer, boolean radiusAdjustable,
                                                   int defaultImportance) {
        addDirectionalPredefinedCriterion(name, layer, radiusAdjustable, defaultImportance, false);
    }

    private void addDirectionalPredefinedCriterion(String name, Layer layer, boolean radiusAdjustable,
                                                   int defaultImportance, boolean positiveOnly) {
        LayerStack.Entry entry = layerStack.add(layer);
        entry.setVisible(false);
        predefinedCriteria.add(new PredefinedCriterion(name, entry, null, radiusAdjustable, true,
                positiveOnly, null, defaultImportance, 500, 350, 650, Double.NaN, Double.NaN));
    }

    private void addCityCriterion(Layer layer, Layer populationSource) {
        LayerStack.Entry entry = layerStack.add(layer);
        entry.setVisible(false);
        predefinedCriteria.add(new PredefinedCriterion("Distance from City", entry, null, true, true,
                false, populationSource, DEFAULT_CITY_IMPORTANCE, DEFAULT_CITY_THRESHOLD,
                350, 650, Double.NaN, Double.NaN));
    }

    private void addPairedPredefinedCriterion(String name, Layer firstLayer, Layer secondLayer,
                                              int defaultImportance, int defaultLowTarget, int defaultHighTarget,
                                              double targetMinimum, double targetMaximum) {
        LayerStack.Entry firstEntry = layerStack.add(firstLayer);
        LayerStack.Entry secondEntry = layerStack.add(secondLayer);
        firstEntry.setVisible(false);
        secondEntry.setVisible(false);
        predefinedCriteria.add(new PredefinedCriterion(name, firstEntry, secondEntry, false, false,
                false, null, defaultImportance, 500, defaultLowTarget, defaultHighTarget,
                targetMinimum, targetMaximum));
    }

    private JPanel createSidebar() {
        JPanel sidebar = new JPanel();
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));
        sidebar.setBackground(SURFACE);
        sidebar.setAlignmentX(Component.LEFT_ALIGNMENT);
        sidebar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        sidebar.setBorder(BorderFactory.createEmptyBorder(16, 0, 14, 0));
        sidebar.add(heading("Location Suitability"));
        sidebar.add(Box.createVerticalStrut(10));
        addSuitabilityControls(sidebar);
        addScoreLegend(sidebar);
        sidebar.add(Box.createVerticalGlue());
        return sidebar;
    }

    private void addScoreLegend(JPanel sidebar) {
        sidebar.add(Box.createVerticalStrut(18));
        sidebar.add(heading("Suitability score"));
        sidebar.add(Box.createVerticalStrut(8));
        legendPanel = new LegendPanel();
        legendPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        legendPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 70));
        sidebar.add(legendPanel);
    }

    private void addSuitabilityControls(JPanel sidebar) {
        sidebar.add(Box.createVerticalStrut(22));
        sidebar.add(heading("Criteria"));
        sidebar.add(Box.createVerticalStrut(5));

        suitabilityCriteriaPanel.setLayout(new BoxLayout(suitabilityCriteriaPanel, BoxLayout.Y_AXIS));
        suitabilityCriteriaPanel.setBackground(SURFACE);
        suitabilityCriteriaPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        suitabilityCriteriaPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        sidebar.add(Box.createVerticalStrut(7));
        sidebar.add(suitabilityCriteriaPanel);
        for (PredefinedCriterion criterion : predefinedCriteria) {
            addFixedCriterionControl(criterion);
        }

        calculateSuitabilityButton = new JButton("Update Result");
        calculateSuitabilityButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        calculateSuitabilityButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        calculateSuitabilityButton.addActionListener(event -> calculateSuitability());
        sidebar.add(Box.createVerticalStrut(7));
        sidebar.add(calculateSuitabilityButton);

        suitabilitySummary = new JLabel("Highest score and locations will appear here.");
        suitabilitySummary.setForeground(MUTED_FOREGROUND);
        suitabilitySummary.setFont(suitabilitySummary.getFont().deriveFont(11f));
        suitabilitySummary.setAlignmentX(Component.LEFT_ALIGNMENT);
        suitabilitySummary.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        sidebar.add(Box.createVerticalStrut(5));
        sidebar.add(suitabilitySummary);
        updateFixedSuitabilityControls();
    }

    private void addFixedCriterionControl(PredefinedCriterion definition) {
        FixedCriterionControl criterion = new FixedCriterionControl(definition);
        fixedCriterionControls.add(criterion);

        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
        row.setBackground(SURFACE);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                BorderFactory.createEmptyBorder(6, 0, 8, 0)));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 260));

        JLabel name = new JLabel(definition.name);
        name.setFont(name.getFont().deriveFont(Font.BOLD));
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(name);

        criterion.importanceLabel.setForeground(MUTED_FOREGROUND);
        criterion.importanceLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        criterion.importanceSlider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        criterion.importanceSlider.setToolTipText(definition.directional
                ? definition.positiveOnly
                ? "Higher values are preferred; slider value sets importance"
                : "Negative favors lower values; positive favors higher values; magnitude sets importance"
                : "Relative importance, from 0% to 100%");
        if (definition.directional) {
            criterion.importanceSlider.setMajorTickSpacing(50);
            criterion.importanceSlider.setPaintTicks(true);
        }
        row.add(Box.createVerticalStrut(3));
        row.add(criterion.importanceLabel);
        row.add(criterion.importanceSlider);

        if (!definition.directional || definition.thresholdSource != null) {
            criterion.thresholdLabel.setForeground(MUTED_FOREGROUND);
            criterion.thresholdLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.add(Box.createVerticalStrut(2));
            row.add(criterion.thresholdLabel);
        }
        if (criterion.thresholdSlider != null) {
            criterion.thresholdSlider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            criterion.thresholdSlider.setToolTipText(definition.thresholdSource == null
                    ? "Target threshold within this criterion's data range"
                    : "Minimum population value that defines a city");
            row.add(criterion.thresholdSlider);
            criterion.thresholdSlider.addChangeListener(event -> updateFixedCriterionLabels(criterion));
        }
        if (criterion.lowerThresholdSlider != null) {
            JLabel januaryLabel = new JLabel("January temperature");
            JLabel julyLabel = new JLabel("July temperature");
            januaryLabel.setForeground(MUTED_FOREGROUND);
            julyLabel.setForeground(MUTED_FOREGROUND);
            criterion.lowerThresholdSlider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            criterion.lowerThresholdSlider.setToolTipText("January temperature target in °C");
            criterion.upperThresholdSlider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            criterion.upperThresholdSlider.setToolTipText("July temperature target in °C");
            row.add(januaryLabel);
            row.add(criterion.lowerThresholdSlider);
            row.add(julyLabel);
            row.add(criterion.upperThresholdSlider);
            criterion.lowerThresholdSlider.addChangeListener(event -> updateFixedCriterionLabels(criterion));
            criterion.upperThresholdSlider.addChangeListener(event -> updateFixedCriterionLabels(criterion));
        }
        if (criterion.radiusSlider != null) {
            criterion.radiusLabel.setForeground(MUTED_FOREGROUND);
            criterion.radiusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            criterion.radiusSlider.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            criterion.radiusSlider.setMajorTickSpacing(50);
            criterion.radiusSlider.setPaintTicks(true);
            criterion.radiusSlider.setToolTipText("Distance in pixels over which this criterion has influence");
            row.add(Box.createVerticalStrut(2));
            row.add(criterion.radiusLabel);
            row.add(criterion.radiusSlider);
            criterion.radiusSlider.addChangeListener(event -> updateFixedCriterionLabels(criterion));
        }
        suitabilityCriteriaPanel.add(row);

        criterion.importanceSlider.addChangeListener(event -> {
            updateFixedCriterionLabels(criterion);
            updateFixedSuitabilityControls();
            if (!hasFixedCriterionImportance()) {
                if (suitabilityScoreEntry != null) {
                    suitabilityScoreEntry.setVisible(false);
                }
                if (suitabilityHotspotEntry != null) {
                    suitabilityHotspotEntry.setVisible(false);
                }
                updateView();
            }
        });
        updateFixedCriterionLabels(criterion);
    }

    private void updateFixedCriterionLabels(FixedCriterionControl criterion) {
        int signedImportance = criterion.importanceSlider.getValue();
        if (criterion.definition.directional) {
            String direction = signedImportance < 0 ? "lower values" : signedImportance > 0 ? "higher values" : "off";
            criterion.importanceLabel.setText("Importance / preference: "
                    + (signedImportance > 0 ? "+" : "") + signedImportance + "% (" + direction + ")");
        } else {
            criterion.importanceLabel.setText("Importance: " + signedImportance + "%");
        }
        if (criterion.lowerThresholdSlider != null) {
            criterion.thresholdLabel.setText("January: " + formatValue(rangeThresholdValue(
                    criterion.lowerThresholdSlider.getValue(), criterion.minimum, criterion.maximum)) + "°C"
                    + "   July: " + formatValue(rangeThresholdValue(criterion.upperThresholdSlider.getValue(),
                    criterion.secondMinimum, criterion.secondMaximum)) + "°C");
        } else if (criterion.thresholdSlider != null) {
            String label = criterion.definition.thresholdSource == null ? "Target: " : "City threshold: > ";
            criterion.thresholdLabel.setText(label + formatValue(thresholdValue(criterion)));
        }
        if (criterion.radiusSlider != null) {
            criterion.radiusLabel.setText("Radius of influence: " + criterion.radiusSlider.getValue() + " pixels");
        }
    }

    private double thresholdValue(FixedCriterionControl criterion) {
        double fraction = criterion.thresholdSlider.getValue() / 1000.0;
        double minimum = criterion.definition.thresholdSource == null
                ? criterion.minimum : criterion.thresholdSourceMinimum;
        double maximum = criterion.definition.thresholdSource == null
                ? criterion.maximum : criterion.thresholdSourceMaximum;
        return minimum * (1 - fraction) + maximum * fraction;
    }

    private double rangeThresholdValue(int sliderValue, double minimum, double maximum) {
        double fraction = sliderValue / 1000.0;
        return minimum * (1 - fraction) + maximum * fraction;
    }

    private double influenceRadiusPixels(FixedCriterionControl criterion) {
        return criterion.radiusSlider.getValue();
    }

    private void updateFixedSuitabilityControls() {
        if (calculateSuitabilityButton != null) {
            calculateSuitabilityButton.setEnabled(hasFixedCriterionImportance());
        }
    }

    private boolean hasFixedCriterionImportance() {
        for (FixedCriterionControl criterion : fixedCriterionControls) {
            if (criterion.importanceSlider.getValue() != 0) {
                return true;
            }
        }
        return false;
    }

    private String formatValue(double value) {
        double magnitude = Math.abs(value);
        if (!Double.isFinite(value)) {
            return String.valueOf(value);
        }
        return magnitude >= 1e7 || (magnitude > 0 && magnitude < 1e-4)
                ? String.format(Locale.ROOT, "%.4e", value)
                : String.format(Locale.ROOT, "%.4f", value);
    }

    private void calculateSuitability() {
        List<SuitabilityScorer.Criterion> criteria = new ArrayList<>();
        List<LayerStack.Entry> inputs = new ArrayList<>();
        for (FixedCriterionControl control : fixedCriterionControls) {
            LayerStack.Entry entry = control.definition.entry;
            Layer criterionLayer = entry.getLayer();
            int signedImportance = control.importanceSlider.getValue();
            double importance = Math.abs(signedImportance) / 100.0;
            if (control.definition.thresholdSource != null) {
                Layer cityDistance = distanceFromPopulationAboveThreshold(control.definition.thresholdSource,
                        thresholdValue(control), landDomain, criterionLayer.name);
                System.arraycopy(cityDistance.values, 0, criterionLayer.values, 0, criterionLayer.values.length);
            }
            if (control.definition.secondEntry != null) {
                criteria.add(new SuitabilityScorer.Criterion(entry.getLayer(),
                        control.definition.secondEntry.getLayer(), importance,
                        rangeThresholdValue(control.lowerThresholdSlider.getValue(),
                                control.minimum, control.maximum),
                        rangeThresholdValue(control.upperThresholdSlider.getValue(),
                                control.secondMinimum, control.secondMaximum)));
                inputs.add(control.definition.secondEntry);
            } else if (control.definition.directional) {
                if (control.radiusSlider != null) {
                    criteria.add(SuitabilityScorer.Criterion.withSignedDirectionalImportanceAndRadius(criterionLayer,
                            signedImportance, influenceRadiusPixels(control), 1));
                } else {
                    criteria.add(SuitabilityScorer.Criterion.withSignedDirectionalImportance(
                            criterionLayer, signedImportance, 1));
                }
            } else {
                criteria.add(new SuitabilityScorer.Criterion(criterionLayer, importance,
                        thresholdValue(control)));
            }
            inputs.add(entry);
        }

        try {
            if (suitabilityScoreEntry != null) {
                suitabilityScoreEntry.setVisible(false);
            }
            if (suitabilityHotspotEntry != null) {
                suitabilityHotspotEntry.setVisible(false);
            }
            SuitabilityScorer.Result result = SuitabilityScorer.calculate(criteria, null, landDomain,
                    "suitability_score", "highest_scoring_locations");
            suitabilityScoreEntry = layerStack.addResultAboveInputs(
                    result.getScoreLayer(), inputs);
            suitabilityScoreEntry.setPalette(LayerStack.Palette.VIRIDIS);
            suitabilityHotspotEntry = layerStack.addResultAboveInputs(
                    result.getHotspotLayer(), inputs);
            suitabilityHotspotEntry.setVisible(false);
            selectLayer(layerStack.indexOf(suitabilityScoreEntry));

            Layer hotspotLayer = result.getHotspotLayer();
            int firstHotspot = 0;
            while (firstHotspot < hotspotLayer.values.length
                    && hotspotLayer.values[firstHotspot] == hotspotLayer.nullValue) {
                firstHotspot++;
            }
            int row = firstHotspot / hotspotLayer.nCols + 1;
            int column = firstHotspot % hotspotLayer.nCols + 1;
            suitabilitySummary.setText(String.format(Locale.ROOT,
                    "<html>Highest score: %.4f<br>%d top location(s); first at row %d, col %d</html>",
                    result.getHighestScore(), result.getHighestCellCount(), row, column));

            updateView();
            status.setText(String.format(Locale.ROOT, "Created suitability score %.4f at %d location(s)",
                    result.getHighestScore(), result.getHighestCellCount()));
        } catch (RuntimeException exception) {
            showError("Unable to calculate suitability", exception);
        }
    }

    private LayerStack.Entry selectedEntry() {
        return selectedLayerIndex >= 0 && selectedLayerIndex < layerStack.size()
                ? layerStack.getEntries().get(selectedLayerIndex) : null;
    }

    private void updateScoreLegend() {
        if (legendPanel != null) {
            legendPanel.setEntry(selectedEntry());
        }
    }

    private JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 16f));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private void selectLayer(int index) {
        selectedLayerIndex = index >= 0 && index < layerStack.size() ? index : -1;
        updateScoreLegend();
    }

    private void updateView() {
        BufferedImage image = createMapImage();
        mapPanel.setImage(image);
        if (image == null) {
            mapPanel.setPreferredSize(new Dimension(720, 600));
        }
        mapPanel.revalidate();
        mapPanel.repaint();
    }

    private BufferedImage createMapImage() {
        Layer reference = null;
        for (LayerStack.Entry entry : layerStack.getEntries()) {
            if (entry.isVisible()) {
                reference = entry.getLayer();
                break;
            }
        }
        BufferedImage image;
        if (reference == null) {
            if (landDomain == null) {
                return null;
            }
            image = LayerRenderer.renderLandSilhouette(landDomain);
        } else {
            image = LayerRenderer.composite(
                    layerStack.getEntries(), reference.nCols, reference.nRows, BACKGROUND);
        }
        if (suitabilityHotspotEntry != null && layerStack.contains(suitabilityHotspotEntry)) {
            LayerRenderer.drawMaximumMarkers(image, suitabilityHotspotEntry.getLayer());
        }
        if (mapOverlay != null) {
            image = LayerRenderer.overlayImage(image, mapOverlay);
        }
        return image;
    }

    private void showError(String title, Exception exception) {
        String message = exception.getMessage() == null ? exception.toString() : exception.getMessage();
        JOptionPane.showMessageDialog(frame, message, title, JOptionPane.ERROR_MESSAGE);
    }

    static void keepTemperatureTargetsOrdered(JSlider januarySlider, JSlider julySlider) {
        januarySlider.addChangeListener(event -> {
            if (januarySlider.getValue() > julySlider.getValue()) {
                januarySlider.setValue(julySlider.getValue());
            }
        });
        julySlider.addChangeListener(event -> {
            if (julySlider.getValue() < januarySlider.getValue()) {
                julySlider.setValue(januarySlider.getValue());
            }
        });
    }

    private record PredefinedCriterion(String name, LayerStack.Entry entry, LayerStack.Entry secondEntry,
                                       boolean radiusAdjustable, boolean directional, boolean positiveOnly,
                                       Layer thresholdSource, int defaultImportance, int defaultThreshold,
                                       int defaultLowTarget, int defaultHighTarget, double targetMinimum,
                                       double targetMaximum) {
    }

    private static final class FixedCriterionControl {
        private final PredefinedCriterion definition;
        private final JSlider importanceSlider;
        private final JSlider thresholdSlider;
        private final JSlider lowerThresholdSlider;
        private final JSlider upperThresholdSlider;
        private final JSlider radiusSlider;
        private final JLabel importanceLabel = new JLabel();
        private final JLabel thresholdLabel = new JLabel();
        private final JLabel radiusLabel = new JLabel();
        private double minimum = Double.POSITIVE_INFINITY;
        private double maximum = Double.NEGATIVE_INFINITY;
        private double secondMinimum = Double.POSITIVE_INFINITY;
        private double secondMaximum = Double.NEGATIVE_INFINITY;
        private double thresholdSourceMinimum = Double.POSITIVE_INFINITY;
        private double thresholdSourceMaximum = Double.NEGATIVE_INFINITY;

        private FixedCriterionControl(PredefinedCriterion definition) {
            this.definition = definition;
            importanceSlider = definition.directional && !definition.positiveOnly
                    ? new JSlider(-100, 100, definition.defaultImportance)
                    : new JSlider(0, 100, definition.defaultImportance);
            boolean paired = definition.secondEntry != null;
            thresholdSlider = paired || (definition.directional && definition.thresholdSource == null) ? null
                    : new JSlider(0, 1000, definition.defaultThreshold);
            lowerThresholdSlider = paired
                    ? new JSlider(0, 1000, definition.defaultLowTarget) : null;
            upperThresholdSlider = paired
                    ? new JSlider(0, 1000, definition.defaultHighTarget) : null;
            radiusSlider = definition.radiusAdjustable
                    ? new JSlider(1, MAX_INFLUENCE_RADIUS_PIXELS, DEFAULT_INFLUENCE_RADIUS_PIXELS) : null;
            updateBounds(definition.entry.getLayer(), false);
            if (paired) {
                updateBounds(definition.secondEntry.getLayer(), true);
                if (Double.isFinite(definition.targetMinimum) && Double.isFinite(definition.targetMaximum)) {
                    minimum = definition.targetMinimum;
                    maximum = definition.targetMaximum;
                    secondMinimum = definition.targetMinimum;
                    secondMaximum = definition.targetMaximum;
                }
            }
            if (definition.thresholdSource != null) {
                updateThresholdSourceBounds(definition.thresholdSource);
            }
            if (paired) {
                keepTemperatureTargetsOrdered(lowerThresholdSlider, upperThresholdSlider);
                lowerThresholdSlider.setEnabled(minimum != maximum || secondMinimum != secondMaximum);
                upperThresholdSlider.setEnabled(minimum != maximum || secondMinimum != secondMaximum);
            } else if (thresholdSlider != null) {
                double lower = definition.thresholdSource == null ? minimum : thresholdSourceMinimum;
                double upper = definition.thresholdSource == null ? maximum : thresholdSourceMaximum;
                thresholdSlider.setEnabled(lower != upper);
            }
            if (radiusSlider != null) {
                radiusSlider.setMajorTickSpacing(50);
            }
        }

        private void updateBounds(Layer layer, boolean second) {
            double layerMinimum = layer.getMinimumValue();
            double layerMaximum = layer.getMaximumValue();
            if (Double.isNaN(layerMinimum) || Double.isNaN(layerMaximum)) {
                layerMinimum = 0;
                layerMaximum = 0;
            }
            if (second) {
                secondMinimum = layerMinimum;
                secondMaximum = layerMaximum;
            } else {
                minimum = layerMinimum;
                maximum = layerMaximum;
            }
        }

        private void updateThresholdSourceBounds(Layer layer) {
            double layerMinimum = layer.getMinimumValue();
            double layerMaximum = layer.getMaximumValue();
            if (Double.isNaN(layerMinimum) || Double.isNaN(layerMaximum)) {
                layerMinimum = 0;
                layerMaximum = 0;
            }
            thresholdSourceMinimum = layerMinimum;
            thresholdSourceMaximum = layerMaximum;
        }
    }

}
