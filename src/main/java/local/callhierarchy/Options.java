package local.callhierarchy;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import javax.swing.*;
import static local.callhierarchy.Messages.text;

public final class Options implements Configurable {
    private final Project project;
    private JBCheckBox enabled;
    private JSpinner depth, callers, refs, family, cache;

    public Options(Project project) { this.project = project; }
    @Override public String getDisplayName() { return "Enhanced Call Hierarchy"; }
    private static JSpinner spinner(int max) { return new JSpinner(new SpinnerNumberModel(1,1,max,1)); }

    @Override public JComponent createComponent() {
        enabled = new JBCheckBox(text("enabled"));
        depth = spinner(200);
        callers = spinner(10000);
        refs = spinner(100000);
        family = spinner(10000);
        cache = spinner(1024);
        reset();
        return FormBuilder.createFormBuilder().addComponent(enabled)
                .addLabeledComponent(text("maxDepth"),depth)
                .addLabeledComponent(text("maxCallers"),callers)
                .addLabeledComponent(text("maxRefs"),refs)
                .addLabeledComponent(text("maxFamily"),family)
                .addLabeledComponent(text("maxCache"),cache)
                .addComponent(new JBLabel(text("settings")))
                .addComponentFillVertically(new JPanel(),0).getPanel();
    }

    @Override public boolean isModified() {
        var v = Settings.get(project);
        return enabled.isSelected() != v.enabled || !depth.getValue().equals(v.depth)
                || !callers.getValue().equals(v.callers) || !refs.getValue().equals(v.references)
                || !family.getValue().equals(v.family) || !cache.getValue().equals(v.cache);
    }

    @Override public void reset() {
        var v = Settings.get(project);
        enabled.setSelected(v.enabled);
        var l = v.limits();
        depth.setValue(l.depth());
        callers.setValue(l.callers());
        refs.setValue(l.references());
        family.setValue(l.family());
        cache.setValue(l.cache());
    }

    @Override public void apply() {
        var v = Settings.get(project);
        v.enabled = enabled.isSelected();
        v.depth = (int)depth.getValue();
        v.callers = (int)callers.getValue();
        v.references = (int)refs.getValue();
        v.family = (int)family.getValue();
        v.cache = (int)cache.getValue();
    }

    @Override public void disposeUIResources() {
        enabled = null;
        depth = callers = refs = family = cache = null;
    }
}
