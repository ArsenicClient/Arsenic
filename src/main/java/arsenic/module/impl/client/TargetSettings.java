package arsenic.module.impl.client;

import arsenic.module.property.impl.BooleanProperty;
import arsenic.module.property.impl.EnumProperty;
import arsenic.module.property.impl.doubleproperty.DoubleProperty;

/**
 * Who a combat module may target and in what order. KillAura and AimAssist each show their own set in their advanced
 * settings; the properties are fields of those modules, and this only groups them for {@link TargetManager}.
 */
public final class TargetSettings {

    // the names are shared, because ConfigManager moves the values of the old Targets module over by name
    public static final String SORT_MODE = "Sort Mode", TEAMMATES = "Target Teammates", INVIS = "Target Invis",
            BOTS = "Target Bots", UNARMOURED = "Target UnArmoured", FOV = "Target FOV", RANGE = "Target Range";

    public final EnumProperty<TargetManager.SortMode> sortMode;
    public final BooleanProperty teams, invis, bots, unArmoured;
    public final DoubleProperty fov, range;

    public TargetSettings(EnumProperty<TargetManager.SortMode> sortMode, BooleanProperty teams, BooleanProperty invis,
                          BooleanProperty bots, BooleanProperty unArmoured, DoubleProperty fov, DoubleProperty range) {
        this.sortMode = sortMode;
        this.teams = teams;
        this.invis = invis;
        this.bots = bots;
        this.unArmoured = unArmoured;
        this.fov = fov;
        this.range = range;
    }
}
