package cn.youth996.ui.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Диалоги назначения кнопок руля: список назначений, добавление (с обучением), изменение. */
public final class SteeringKeyDialog {

    private SteeringKeyDialog() {
    }

    public static void show(Activity activity) {
        if (!YouthAccessibilityService.isServiceEnabled()) {
            Toast.makeText(activity, "Включите службу спецвозможностей: без неё кнопки руля недоступны",
                    Toast.LENGTH_LONG).show();
            return;
        }
        showList(activity);
    }

    private static void showList(Activity activity) {
        final List<SteeringKeyManager.Entry> entries = SteeringKeyManager.entries(activity);
        List<String> items = new ArrayList<>();
        for (SteeringKeyManager.Entry e : entries) {
            items.add(SteeringKeyManager.codesLabel(e.codes) + "\n→ "
                    + SteeringKeyManager.actionLabel(e.action));
        }
        items.add("+ Добавить кнопку…");
        new AlertDialog.Builder(activity)
                .setTitle("Кнопки руля")
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == entries.size()) {
                        learn(activity);
                    } else {
                        edit(activity, entries.get(which));
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private static void learn(Activity activity) {
        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Нажмите кнопку на руле")
                .setMessage("Нажмите нужную кнопку один раз. Если ничего не происходит, "
                        + "приложение эту кнопку не видит.")
                .setNegativeButton("Отмена", null)
                .create();
        dialog.setOnDismissListener(d -> SteeringKeyManager.stopLearn());
        SteeringKeyManager.startLearn(codes -> {
            dialog.dismiss();
            chooseAction(activity, codes, null);
        });
        dialog.show();
    }

    private static void edit(Activity activity, SteeringKeyManager.Entry entry) {
        String[] items = {"Изменить действие", "Удалить назначение"};
        new AlertDialog.Builder(activity)
                .setTitle(SteeringKeyManager.codesLabel(entry.codes))
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        chooseAction(activity, entry.codes, entry);
                    } else {
                        SteeringKeyManager.remove(activity, entry);
                        showList(activity);
                    }
                })
                .setNegativeButton("Отмена", (d, w) -> showList(activity))
                .show();
    }

    private static void chooseAction(Activity activity, int[] codes, SteeringKeyManager.Entry old) {
        String[] labels = new String[SteeringKeyManager.ACTIONS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = SteeringKeyManager.ACTIONS[i][1];
        }
        new AlertDialog.Builder(activity)
                .setTitle("Что делать: " + SteeringKeyManager.codesLabel(codes))
                .setItems(labels, (d, which) -> {
                    SteeringKeyManager.assign(activity, codes, SteeringKeyManager.ACTIONS[which][0]);
                    showList(activity);
                })
                .setNegativeButton("Отмена", (d, w) -> showList(activity))
                .show();
    }
}
