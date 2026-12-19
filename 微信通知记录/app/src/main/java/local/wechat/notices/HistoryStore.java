package local.wechat.notices;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;

final class HistoryStore extends SQLiteOpenHelper {
    private static HistoryStore instance;
    private final SharedPreferences settings;
    private static final android.os.HandlerThread worker = new android.os.HandlerThread("NotificationHistory");
    static { worker.start(); }
    static final Handler timer = new Handler(worker.getLooper());
    static final Handler ui = new Handler(Looper.getMainLooper());
    static volatile boolean failed;
    static void run(Runnable task) {
        timer.post(() -> {
            try { task.run(); }
            catch(RuntimeException e) { failed=true; HistoryListener.changed(); }
        });
    }
    private final Runnable expire = () -> {
        try { if (cleanAndSchedule()) HistoryListener.changed(); }
        catch (RuntimeException e) { failed=true; HistoryListener.changed(); }
    };

    static synchronized HistoryStore get(Context context) {
        if (instance == null) instance = new HistoryStore(context.getApplicationContext());
        return instance;
    }

    private HistoryStore(Context context) {
        super(context, "notices.db", null, 4);
        settings = context.getSharedPreferences("recording", Context.MODE_PRIVATE);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notices (_id INTEGER PRIMARY KEY, source TEXT NOT NULL, " +
                "stamp INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, " +
                "chat TEXT NOT NULL DEFAULT '', sender TEXT NOT NULL DEFAULT '', " +
                "UNIQUE(source,stamp,title,body))");
        db.execSQL("CREATE INDEX by_time ON notices(stamp DESC, _id DESC)");
        indexChats(db);
        addRetention(db);
        addGrouping(db);
    }

    private void indexChats(SQLiteDatabase db) {
        db.execSQL("CREATE INDEX by_chat ON notices(chat, stamp DESC, _id DESC)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1) migrateTitles(db);
        if (oldVersion < 3) addRetention(db);
        if (oldVersion < 4) addGrouping(db);
    }

    private void addGrouping(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE notices ADD COLUMN bucket TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE notices ADD COLUMN recall INTEGER NOT NULL DEFAULT 0");
        db.execSQL("UPDATE notices SET bucket=CASE WHEN scope='' THEN 'legacy/'||chat ELSE scope END");
        db.execSQL("CREATE INDEX by_bucket ON notices(bucket,stamp DESC,_id DESC)");
        db.execSQL("CREATE INDEX by_recall ON notices(recall,stamp DESC)"); 
        try (Cursor c=db.rawQuery("SELECT _id,chat,sender,body FROM notices WHERE body LIKE '%撤回%' OR body LIKE '%recalled%'",null)) {
            while(c.moveToNext()) if(RecallPolicy.isNotice(c.getString(3),c.getString(2),c.getString(1)))
                db.execSQL("UPDATE notices SET recall=1 WHERE _id=?",new Object[]{c.getLong(0)});
        }
    }

    private void addRetention(SQLiteDatabase db) {
        // Zero is permanent, including all rows that existed before these modes.
        db.execSQL("ALTER TABLE notices ADD COLUMN expires INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE notices ADD COLUMN scope TEXT NOT NULL DEFAULT ''");
        db.execSQL("CREATE INDEX pending_expiry ON notices(expires) WHERE expires>0");
    }

    private void migrateTitles(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE notices ADD COLUMN chat TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE notices ADD COLUMN sender TEXT NOT NULL DEFAULT ''");
        // Version 1 formatted structured group notifications as "conversation · sender".
        try (Cursor rows = db.rawQuery("SELECT _id,title FROM notices ORDER BY _id", null)) {
            for (boolean more = rows.moveToFirst(); more; more = rows.moveToNext()) {
                String title = rows.getString(1);
                int split = title.lastIndexOf(" · ");
                String name = split < 0 ? title : title.substring(0, split);
                String sender = split < 0 ? "" : title.substring(split + 3);
                ContentValues values = new ContentValues();
                values.put("chat", ConversationName.forMessage("", name, sender, false));
                values.put("sender", sender);
                db.update("notices", values, "_id=?", new String[]{rows.getString(0)});
            }
        }
        indexChats(db);
    }

    boolean temporaryMode() { return settings.getBoolean("temporary", false); }

    void setTemporaryMode(boolean value) { settings.edit().putBoolean("temporary", value).apply(); }

    boolean add(String source, long stamp, String title, String body, String chat, String sender,
                String scope, boolean recall, long now) {
        long event = stamp > 0 ? Math.min(stamp,now) : now;
        long deadline = event + RecallPolicy.WINDOW;
        boolean temporary = temporaryMode();
        ContentValues row = new ContentValues();
        row.put("source", source);
        row.put("stamp", stamp);
        row.put("title", title);
        row.put("body", body);
        row.put("chat", chat);
        row.put("sender", sender);
        row.put("scope", scope);
        String bucket=scope.isEmpty() ? "unknown/" + chat + "/" + source.replaceFirst("/line/[0-9]+$", "") : scope;
        row.put("bucket",bucket);
        row.put("recall",recall ? 1:0);
        boolean matched = recall && !scope.isEmpty() && deadline >= System.currentTimeMillis()
                && RecallPolicy.trusted(body,sender,chat);
        if (temporary && deadline < System.currentTimeMillis()) return false;
        row.put("expires", temporary && !matched ? deadline : 0L);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            try(Cursor c=db.rawQuery("SELECT 1 FROM notices WHERE bucket=? AND stamp=? AND source=? AND sender=? AND body=? LIMIT 1",
                    new String[]{bucket,Long.toString(stamp),source,sender,body})) {
                if(c.moveToFirst()) { db.setTransactionSuccessful(); return false; }
            }
            boolean inserted = db.insertWithOnConflict("notices", null, row,
                    SQLiteDatabase.CONFLICT_IGNORE) != -1;
            if (inserted && matched) {
                // A pending item's expiry is its own timestamp plus WINDOW.
                db.execSQL("UPDATE notices SET expires=0 WHERE scope=? AND expires>0 " +
                                "AND expires BETWEEN ? AND ?",
                        new Object[]{scope, event, deadline});
            }
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    boolean cleanAndSchedule() {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        int removed = db.delete("notices", "expires>0 AND expires<?", new String[]{Long.toString(now)});
        timer.removeCallbacks(expire);
        try (Cursor next = db.rawQuery("SELECT MIN(expires) FROM notices WHERE expires>0", null)) {
            if (next.moveToFirst() && !next.isNull(0))
                timer.postDelayed(expire, Math.max(1L, next.getLong(0) - now + 1));
        }
        return removed > 0;
    }


    static final class Row {
        long id, stamp, expires;
        String chat, body, sender, bucket;
        boolean recall;
        Row(Cursor c) {
            id=c.getLong(0); stamp=c.getLong(1); chat=c.getString(2); body=c.getString(3);
            sender=c.getString(4); expires=c.getLong(5); bucket=c.getString(6); recall=c.getInt(7)!=0;
        }
    }
    java.util.ArrayList<Row> read(String bucket,String query,boolean recalls,long at,int limit) {
        java.util.ArrayList<Row> out=new java.util.ArrayList<>();
        java.util.ArrayList<String> args=new java.util.ArrayList<>();
        String sql="SELECT _id,stamp,chat,body,sender,expires,bucket,recall FROM notices n WHERE (expires=0 OR expires>=?)";
        String now=Long.toString(System.currentTimeMillis());
        args.add(now);
        if(bucket!=null) {
            sql+=" AND bucket=?"; args.add(bucket);
            if(at>0) {
                sql+=" AND stamp BETWEEN ? AND ?";
                args.add(Long.toString(at-RecallPolicy.WINDOW)); args.add(Long.toString(at));
            }
        } else if(recalls) sql+=" AND recall=1";
        else if(query.isEmpty()) {
            sql+=" AND _id IN (SELECT (SELECT _id FROM notices WHERE bucket=c.bucket AND (expires=0 OR expires>=?) ORDER BY stamp DESC,_id DESC LIMIT 1) FROM (SELECT DISTINCT bucket FROM notices) c)";
            args.add(now);
        }
        if(!query.isEmpty()) {
            sql+=" AND (instr(lower(chat),lower(?))>0 OR instr(lower(body),lower(?))>0 OR instr(lower(sender),lower(?))>0)";
            args.add(query); args.add(query); args.add(query);
        }
        sql+=" ORDER BY stamp DESC,_id DESC LIMIT "+limit;
        try (Cursor c=getReadableDatabase().rawQuery(sql,args.toArray(new String[0]))) {
            while(c.moveToNext())out.add(new Row(c));
        }
        return out;
    }
    void erase(String bucket,long id) {
        SQLiteDatabase db=getWritableDatabase();
        if(id>0) db.delete("notices","_id=? AND bucket=?",new String[]{Long.toString(id),bucket});
        else if(bucket!=null) db.delete("notices","bucket=?",new String[]{bucket});
        else db.delete("notices",null,null);
        cleanAndSchedule();
    }
}
