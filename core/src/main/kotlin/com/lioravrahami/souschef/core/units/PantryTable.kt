package com.lioravrahami.souschef.core.units

/**
 * The built-in weights: `weights : name|other name|שם בעברית`, with ` / ` between different ingredients that weigh the same.
 *
 * Weights are grams per US cup (236.6 ml), tablespoon (1/16 cup), teaspoon (1/48 cup) or piece, so that a line can be
 * compared with the chart it comes from: the King Arthur Baking ingredient weight chart for dry baking ingredients
 * (spooned into the cup, not scooped), USDA Standard Reference for everything else. King Arthur is not used for
 * liquids, because it rounds them all to 227 g. A comment tells where the charts disagree or have nothing.
 *
 * Names need no plurals, no other spellings and no varieties that weigh the same: `Pantry` finds "red onions" and
 * "basmati rice" under "onion" and "rice". A variety needs a line of its own when its weight differs, and a name when it is
 * called after another ingredient ("butter beans"). Preparation words count when they are part of a name ("cooked rice").
 *
 * - `*oil` stands for every kind of it, also those named after another ingredient (walnut oil);
 * - `=soda` counts only when nothing else is said (not in "cream soda").
 */
internal object PantryTable {
    /** Names of one ingredient, the main one first, still with their `*` and `=` marks. */
    class Entry(val names: List<String>, val fact: IngredientFact)

    private const val CUP_ML = 236.6
    private val measuresInMl = mapOf("cup" to CUP_ML, "tbsp" to CUP_ML / 16, "tsp" to CUP_ML / 48)

    // King Arthur, but USDA for cornstarch (112 at King Arthur), masa, soy, chickpea, millet and arrowroot. Barley: 85 at King
    // Arthur, 148 at USDA. Sorghum: 138 / 121. Fresh crumbs: 84 / 45. Gluten-free blends: 120 to 156 by brand. Matzo meal: label.
    // Potato flour: 184 / 160; in Israel and Britain the starch goes by that name.
    private const val FLOURS = """
cup=120 : all-purpose flour|flour|ap flour|plain flour|white flour|wheat flour|=flower|all-purpose flower|קמח|קמח לבן|קמח חיטה
cup=120 : bread flour|strong flour|high gluten flour|קמח לחם|קמח חלה
cup=120 : cake flour|קמח עוגות|קמח לעוגות
cup=106 : pastry flour|קמח למאפים
cup=113 : whole wheat flour|whole wheat flower|graham flour|atta flour|atta|קמח מלא|קמח חיטה מלאה
cup=113 : self-rising flour|self-raising flour|קמח תופח
cup=106 : rye flour|pumpernickel flour|קמח שיפון
cup=99  : spelt flour|קמח כוסמין
cup=120 : buckwheat flour|קמח כוסמת
cup=113 : barley flour|קמח שעורה
cup=92  : oat flour|ground oats|קמח שיבולת שועל|שיבולת שועל טחונה
cup=142 : rice flour|ground rice|קמח אורז
cup=120 : glutinous rice flour|sweet rice flour|mochiko|קמח אורז דביק
cup=96  : almond flour|almond meal|ground almonds|קמח שקדים|אבקת שקדים|שקדים טחונים
cup=89  : hazelnut flour|hazelnut meal|ground hazelnuts|קמח אגוזי לוז|אגוזי לוז טחונים
cup=128 : coconut flour|קמח קוקוס
cup=92  : chickpea flour|garbanzo bean flour|garbanzo flour|gram flour|besan|קמח חומוס
cup=110 : quinoa flour|קמח קינואה
cup=135 : teff flour|קמח טף
cup=130 : sorghum flour|קמח דורה|קמח סורגום
cup=119 : millet flour|קמח דוחן
cup=103 : amaranth flour|קמח אמרנט
cup=88  : soy flour|soya flour|קמח סויה
cup=140 : gluten-free flour|gluten-free flour blend|gluten-free flour mix|gluten-free all-purpose flour|קמח ללא גלוטן
cup=120 : baking mix|bisquick|תערובת אפייה
cup=144 : vital wheat gluten|wheat gluten|gluten|גלוטן|גלוטן חיטה
cup=165 : semolina|semolina flour|farina|cream of wheat|סולת|קמח סולת
cup=138 : cornmeal|קמח תירס
cup=115 : masa harina|masa|מאסה הרינה / fine cornmeal|maize flour|קמח תירס דק
cup=163 : polenta|coarse cornmeal|פולנטה / grits|corn grits|גריסי תירס
cup=128 : cornstarch|corn flour|maizena|קורנפלור|עמילן תירס
cup=152 : potato starch|קמח תפוחי אדמה|עמילן תפוחי אדמה
cup=160 : potato flour|אבקת תפוחי אדמה
cup=113 : tapioca starch|tapioca flour|cassava starch|קמח טפיוקה|עמילן טפיוקה
cup=152 : tapioca pearls|tapioca|פניני טפיוקה|טפיוקה
cup=128 : arrowroot|arrowroot powder|arrowroot starch|arrowroot flour|ארורוט|עמילן ארורוט
cup=116 : matzo meal|matzah meal|matzo cake meal|קמח מצה|קמח מצות
cup=112 : breadcrumbs|פירורי לחם
cup=60  : fresh breadcrumbs|soft breadcrumbs|פירורי לחם טריים
cup=50  : panko|panko breadcrumbs|japanese breadcrumbs|פנקו|פירורי פנקו|פירורי לחם פנקו
cup=100 : biscuit crumbs|graham cracker crumbs|cracker crumbs|crushed biscuits|crushed graham crackers|פירורי ביסקוויטים|ביסקוויטים טחונים|ביסקוויטים מרוסקים
cup=85  : cookie crumbs|crushed cookies|פירורי עוגיות|עוגיות טחונות|עוגיות מרוסקות
cup=88  : cornflake crumbs|crushed cornflakes|פירורי קורנפלקס|קורנפלקס טחון|קורנפלקס מרוסק
"""

    // USDA; oats King Arthur (USDA: 81). Steel-cut oats, orzo, freekeh, pearl couscous: labels. Pasta shapes: USDA and labels
    // (dry elbows 113 to 122, farfalle 56 to 85; cooked spaghetti 124 loose, 151 packed).
    private const val GRAINS = """
cup=89  : rolled oats|oats|oatmeal|porridge oats|oat flakes|שיבולת שועל|קוואקר|פתיתי שיבולת שועל
cup=234 : porridge|cooked oats|cooked oatmeal|דייסת שיבולת שועל|דייסת קוואקר
cup=160 : steel-cut oats|pinhead oats|irish oats|גריסי שיבולת שועל
cup=94  : oat bran|סובין שיבולת שועל
cup=60  : wheat bran|bran|סובין|סובין חיטה
cup=115 : wheat germ|נבט חיטה
cup=115 : granola|גרנולה / muesli|מוזלי
cup=28  : cornflakes|קורנפלקס
cup=28  : crisped rice|crispy rice cereal|rice krispies|פצפוצי אורז
cup=14  : puffed rice|אורז תפוח
cup=35  : bread cubes|cubed bread|קוביות לחם / croutons|קרוטונים
cup=205 : popcorn kernels|popping corn|unpopped popcorn|גרעיני פופקורן|תירס לפופקורן
cup=8   : popcorn|popped corn|פופקורן
cup=185 : rice|אורז
cup=158 : cooked rice|אורז מבושל
cup=195 : cooked brown rice|אורז מלא מבושל
cup=95  : instant rice|minute rice|אורז אינסטנט
cup=200 : short-grain rice|medium-grain rice|round rice|sushi rice|risotto rice|arborio rice|אורז עגול|אורז לסושי|אורז סושי|אורז לריזוטו|אורז ריזוטו|אורז ארבוריו
cup=160 : wild rice|אורז בר
cup=173 : couscous|קוסקוס
cup=157 : cooked couscous|קוסקוס מבושל|קוסקוס מוכן
cup=150 : pearl couscous|israeli couscous|ptitim|פתיתים|פתיתים אפויים|קוסקוס ישראלי
cup=140 : bulgur|bulgur wheat|cracked wheat|בורגול
cup=182 : cooked bulgur|בורגול מבושל
cup=170 : quinoa|קינואה
cup=185 : cooked quinoa|קינואה מבושלת
cup=170 : buckwheat|buckwheat groats|kasha|כוסמת
cup=200 : pearl barley|barley|גריסי פנינה|גריסים|שעורה
cup=157 : cooked barley|cooked pearl barley|גריסים מבושלים|גריסי פנינה מבושלים
cup=200 : millet|דוחן
cup=174 : cooked millet|דוחן מבושל
cup=185 : wheat berries|גרגירי חיטה|גרעיני חיטה|=חיטה / farro|פארו
cup=174 : spelt berries|גרגירי כוסמין|=כוסמין
cup=165 : freekeh|פריקה
cup=193 : amaranth|אמרנט / teff|טף
cup=100 : *pasta|*פסטה|*פסטת
cup=115 : macaroni|elbow pasta|מקרוני
cup=91  : spaghetti|ספגטי / linguine|לינגוויני / fettuccine|פטוצ'יני
cup=85  : penne|פנה / fusilli|rotini|פוזילי
cup=75  : farfalle|bow tie pasta|פרפלה / rigatoni|ריגטוני
cup=120 : *cooked pasta|*פסטה מבושלת / cooked macaroni|מקרוני מבושל
cup=124 : cooked spaghetti|ספגטי מבושל / cooked linguine|לינגוויני מבושל / cooked fettuccine|פטוצ'יני מבושל
cup=107 : cooked penne|פנה מבושל / cooked fusilli|cooked rotini|פוזילי מבושל / cooked farfalle|פרפלה מבושל / cooked rigatoni|ריגטוני מבושל
cup=180 : orzo|risoni|אורזו
cup=38  : egg noodles|אטריות ביצים
cup=160 : cooked noodles|cooked egg noodles|אטריות מבושלות
cup=176 : cooked rice noodles|אטריות אורז מבושלות
"""

    // USDA. Textured soy: label.
    private const val LEGUMES = """
cup=192 : lentils|orange lentils|עדשים
cup=198 : cooked lentils|drained lentils|עדשים מבושלות
cup=200 : chickpeas|garbanzo beans|garbanzos|גרגירי חומוס|גרגרי חומוס|חומוס
cup=164 : cooked chickpeas|drained chickpeas|soaked chickpeas|cooked garbanzo beans|גרגירי חומוס מבושלים|גרגרי חומוס מבושלים|חומוס מבושל|חומוס מושרה|גרגירי חומוס מושרים
cup=246 : hummus|hummus spread|ממרח חומוס|סלט חומוס
cup=190 : beans|שעועית
cup=178 : butter beans|lima beans|שעועית לימה
cup=177 : cooked beans|drained beans|soaked beans|שעועית מבושלת|שעועית מושרית
cup=188 : cooked butter beans|cooked lima beans|שעועית לימה מבושלת
cup=254 : baked beans|שעועית אפויה|שעועית ברוטב
cup=240 : refried beans|שעועית מטוגנת / mashed beans|שעועית מעוכה / mashed chickpeas|גרגירי חומוס מעוכים|חומוס מעוך
cup=207 : mung beans|מש|שעועית מש
cup=186 : soybeans|soya beans|פולי סויה
cup=155 : edamame|אדממה|פולי אדממה
cup=150 : fava beans|broad beans|פול
cup=170 : cooked fava beans|cooked broad beans|פול מבושל
cup=167 : black-eyed peas|black-eyed beans|cowpeas|לוביה
cup=197 : split peas|dried peas|אפונה יבשה|אפונה שבורה
cup=145 : peas|אפונה
cup=160 : cooked peas|אפונה מבושלת
cup=63  : snow peas|snap peas|sugar snap peas|sugar peas|mangetout|אפונת שלג|אפונת סוכר|אפונה סינית
cup=104 : bean sprouts|mung bean sprouts|נבטים|נבטי שעועית|נבטי מש
cup=250 : tofu|טופו
cup=166 : tempeh|טמפה
cup=96  : textured vegetable protein|tvp|soy granules|פתיתי סויה
"""

    // USDA, next to King Arthur mostly within 5 %. Flax: 168 / 140. Chia: 148 at King Arthur, 170 by bulk density.
    // Nigella, psyllium: labels. Pistachio paste, cookie butter: King Arthur.
    private const val NUTS_AND_SEEDS = """
cup=143 : almonds|שקדים
cup=90  : sliced almonds|flaked almonds|almond flakes|שקדים פרוסים|פתיתי שקדים
cup=110 : slivered almonds|almond slivers|שקדים חתוכים|גפרורי שקדים
cup=115 : walnuts|chopped walnuts|אגוזי מלך|אגוז מלך|אגוזים
cup=100 : walnut halves|חצאי אגוזי מלך
cup=80  : ground walnuts|walnut meal|אגוזי מלך טחונים|אגוזים טחונים
cup=109 : pecans|פקאן|אגוזי פקאן
cup=100 : pecan halves|חצאי פקאן
cup=80  : ground pecans|pecan meal|פקאן טחון
cup=135 : hazelnuts|filberts|אגוזי לוז|אגוז לוז
cup=115 : chopped hazelnuts|אגוזי לוז קצוצים
cup=130 : cashews|cashew nuts|קשיו|אגוזי קשיו
cup=123 : pistachios|pistachio nuts|פיסטוק
cup=146 : peanuts|groundnuts|בוטנים
cup=134 : macadamia nuts|macadamias|מקדמיה|אגוזי מקדמיה
cup=135 : pine nuts|pignoli|צנוברים
cup=133 : brazil nuts|אגוזי ברזיל
cup=145 : chestnuts|ערמונים
cup=120 : nuts|mixed nuts|אגוזים מעורבים|תערובת אגוזים
cup=144 : sesame seeds|sesame|שומשום|זרעי שומשום
cup=140 : sunflower seeds|sunflower kernels|גרעיני חמנייה|זרעי חמנייה
cup=129 : pumpkin seeds|pepitas|גרעיני דלעת|זרעי דלעת
cup=140 : poppy seeds|פרג|זרעי פרג
cup=160 : flaxseed|linseed|זרעי פשתן|פשתן
cup=104 : ground flaxseed|ground linseed|flaxseed meal|flax meal|זרעי פשתן טחונים|פשתן טחון|קמח פשתן
cup=160 : chia seeds|chia|זרעי צ'יה|צ'יה
cup=160 : hemp seeds|hemp hearts|זרעי המפ|זרעי קנבוס
tsp=2.5 : nigella seeds|nigella|kalonji|קצח|זרעי קצח
tbsp=5  : psyllium husk|psyllium|פסיליום|קליפות פסיליום
cup=258 : peanut butter|חמאת בוטנים|ממרח בוטנים
cup=256 : almond butter|nut butter|חמאת שקדים|ממרח שקדים|חמאת אגוזים / cashew butter|חמאת קשיו|ממרח קשיו / hazelnut butter|חמאת אגוזי לוז / sunflower seed butter|sunflower butter|seed butter|חמאת גרעיני חמנייה
cup=240 : tahini|tahini paste|sesame paste|sesame butter|טחינה
cup=300 : chocolate spread|hazelnut spread|chocolate hazelnut spread|nutella|ממרח שוקולד|ממרח אגוזי לוז|נוטלה
cup=288 : cookie butter|biscoff spread|speculoos spread|lotus spread|ממרח לוטוס
cup=312 : pistachio paste|pistachio butter|pistachio cream|ממרח פיסטוק|מחית פיסטוק|קרם פיסטוק / praline paste|hazelnut paste|hazelnut praline paste|מחית אגוזי לוז|ממרח פרלינה
cup=260 : almond paste|marzipan|מרציפן
"""

    // King Arthur for sugars, USDA for syrups. Date syrup, pomegranate molasses, sweeteners, sprinkles: labels.
    // Simple syrup: density of equal parts. Caramel: 284 (candies) to 328 (sauce).
    private const val SWEET = """
cup=198 : sugar|granulated sugar|white sugar|caster sugar|סוכר|סוכר לבן
cup=213 : brown sugar|muscovado|muscovado sugar|סוכר חום
cup=220 : demerara sugar|סוכר דמררה|סוכר חום דמררה
cup=113 : powdered sugar|confectioners' sugar|icing sugar|אבקת סוכר
cup=198 : vanilla sugar|סוכר וניל|סוכר ונילי
cup=200 : cinnamon sugar|סוכר קינמון
cup=154 : coconut sugar|סוכר קוקוס
cup=156 : maple sugar|סוכר מייפל
tsp=4   : erythritol|אריתריטול / xylitol|קסיליטול
cup=339 : honey|דבש
cup=315 : maple syrup|maple|סירופ מייפל|מייפל
cup=320 : date syrup|silan|date honey|סילאן|דבש תמרים|סירופ תמרים
cup=320 : pomegranate molasses|רכז רימונים|דבש רימונים
cup=335 : corn syrup|סירופ תירס / glucose syrup|glucose|סירופ גלוקוזה|גלוקוזה / golden syrup|סירופ זהוב
cup=337 : molasses|treacle|מולסה / malt syrup|barley malt syrup|malt extract|סירופ לתת
cup=331 : agave syrup|agave nectar|agave|סירופ אגבה|אגבה
cup=293 : simple syrup|sugar syrup|סירופ סוכר|מי סוכר
cup=300 : chocolate syrup|chocolate sauce|סירופ שוקולד|רוטב שוקולד
cup=320 : *syrup|*סירופ
cup=320 : *jam|*jelly|*marmalade|*preserves|*ריבה|*ריבת|*קונפיטורה|*קונפיטורת
cup=305 : dulce de leche|ריבת חלב / caramel|קרמל
cup=328 : caramel sauce|butterscotch|butterscotch sauce|רוטב קרמל
cup=156 : toffee bits|toffee|toffee chunks|caramel bits|שברי טופי|שברי קרמל|טופי
cup=306 : condensed milk|חלב מרוכז
cup=50 piece=7 : marshmallow|מרשמלו
cup=123 : marshmallow fluff|marshmallow creme|marshmallow cream|marshmallow spread|ממרח מרשמלו
cup=45  : mini marshmallows|miniature marshmallows|מיני מרשמלו|מרשמלו מיני
tsp=4   : sprinkles|סוכריות צבעוניות
cup=85  : cocoa powder|cocoa|cacao powder|cacao|קקאו|אבקת קקאו
cup=170 : chocolate chips|chocolate chunks|chocolate drops|שוקולד צ'יפס|פתיתי שוקולד
cup=170 : chocolate|milk chocolate|שוקולד|שוקולד חלב
cup=132 : grated chocolate|שוקולד מגורד
cup=250 : hot chocolate|hot cocoa|chocolate milk|שוקו
cup=120 : cocoa nibs|cacao nibs|ניבס קקאו
"""

    // USDA. Coconut milk: 241 at King Arthur, 226 canned / 240 fresh at USDA; 240 fits what it is made of.
    // White cheese, labneh: as yogurt. Mascarpone: King Arthur.
    private const val DAIRY = """
cup=244 : *milk|soymilk|almondmilk|oatmilk|*חלב
cup=245 : buttermilk|רוויון|חובצה / kefir|קפיר
cup=245 : *yogurt|*יוגורט|אשל|=גיל / skyr|סקיר
cup=144 : frozen yogurt|יוגורט קפוא
cup=238 : heavy cream|cream|whipping cream|שמנת|שמנת מתוקה|שמנת להקצפה
cup=242 : half and half|light cream|coffee cream|שמנת לקפה|שמנת לבישול
cup=230 : sour cream|smetana|שמנת חמוצה / creme fraiche|קרם פרש
cup=120 : whipped cream|שמנת מוקצפת|קצפת
cup=252 : evaporated milk|חלב מאודה
cup=120 : milk powder|powdered milk|dry milk|אבקת חלב / buttermilk powder|dry buttermilk|אבקת רוויון|אבקת חובצה
cup=140 : malted milk powder|malt powder|אבקת לתת
cup=240 : coconut milk|חלב קוקוס / coconut cream|קרם קוקוס|שמנת קוקוס
cup=288 : condensed coconut milk|חלב קוקוס מרוכז
cup=114 : coconut milk powder|אבקת חלב קוקוס|אבקת קוקוס
cup=280 : custard|קסטרד / pastry cream|קרם פטיסייר
cup=132 : *ice cream|gelato|*גלידה|*גלידת
cup=232 : cream cheese|philadelphia|גבינת שמנת|פילדלפיה / mascarpone|mascarpone cheese|מסקרפונה|גבינת מסקרפונה
cup=226 : cottage cheese|=cottage|קוטג'|גבינת קוטג'
cup=246 : ricotta|ricotta cheese|ריקוטה|גבינת ריקוטה
cup=245 : white cheese|soft cheese|גבינה לבנה / quark|fromage blanc|קווארק / labneh|לאבנה|לבאנה|=לבנה
cup=150 : feta|feta cheese|פטה|גבינת פטה / bulgarian cheese|גבינה בולגרית|=בולגרית|גבינה צפתית|גבינה מלוחה
cup=113 : grated cheese|cheese|גבינה מגורדת|גבינה צהובה|גבינת עמק|=עמק / cheddar|cheddar cheese|צ'דר|גבינת צ'דר / mozzarella|mozzarella cheese|מוצרלה|גבינת מוצרלה / gouda|gouda cheese|גאודה|גבינת גאודה
cup=113 : emmental|emmental cheese|אמנטל / gruyere|gruyere cheese|גרוייר / edam|edam cheese|גבינת אדם / monterey jack|monterey jack cheese|pepper jack|pepper jack cheese|מונטריי ג'ק / provolone|provolone cheese|פרובולונה / kashkaval|kashkaval cheese|קשקבל
cup=132 : diced cheese|קוביות גבינה צהובה
cup=100 : parmesan|grated parmesan|parmesan cheese|parmigiano|parmigiano reggiano|grana padano|פרמזן|גבינת פרמזן / pecorino|pecorino cheese|pecorino romano|romano cheese|פקורינו
cup=135 : blue cheese|gorgonzola|roquefort|stilton|גבינה כחולה|גורגונזולה|רוקפור
cup=243 piece=50 : egg|ביצה|ביצי
cup=243 piece=33 : egg white|חלבון|חלבון ביצה|חלבוני ביצה|לבן ביצה
cup=243 piece=17 : egg yolk|yolk|חלמון|חלמון ביצה|חלמוני ביצה
cup=136 piece=50 : boiled egg|ביצה קשה|ביצים קשות|ביצה מבושלת
cup=90  : egg powder|powdered eggs|dried egg|egg white powder|dried egg white|אבקת ביצים|אבקת חלבון ביצה
piece=9  : quail egg|ביצת שליו|ביצי שליו
piece=70 : duck egg|ביצת ברווז|ביצי ברווז
"""

    // USDA. Shortening: 184 King Arthur, 192 label, 205 USDA.
    private const val FATS = """
cup=227 : butter|חמאה
piece=113 : stick of butter|stick butter|סטיק חמאה
cup=227 : margarine|מרגרינה
cup=205 : ghee|clarified butter|סמנה|גהי|חמאה מזוקקת
cup=218 : vegetable oil|*oil|*שמן
cup=216 : olive oil|שמן זית
cup=192 : shortening|vegetable shortening|שומן צמחי
cup=205 : lard|שומן חזיר / schmaltz|chicken fat|duck fat|goose fat|שמאלץ|שומן עוף|שומן אווז / beef tallow|bacon grease|שומן בקר
cup=220 : mayonnaise|mayo|מיונז
"""

    // USDA; yeast and gelatin from their 7 g packets (2 1/4 tsp). Israeli packets of baking powder and vanilla sugar hold 10 g,
    // Israeli yeast cubes 50 g. Kosher salt without a brand: between Diamond Crystal and Morton. Sea salt: a coarse one.
    // Flaky salt: twice the volume of table salt. Soup powder: label.
    private const val LEAVENERS_AND_SALTS = """
tsp=4.6 : baking powder|אבקת אפייה
piece=10 : packet of baking powder|sachet of baking powder|שקית אבקת אפייה|שקיות אבקת אפייה|שקיק אבקת אפייה
tsp=4.6 : baking soda|bicarbonate of soda|sodium bicarbonate|bicarb|=soda|סודה לשתייה
piece=10 : packet of vanilla sugar|sachet of vanilla sugar|שקית סוכר וניל|שקיות סוכר וניל|שקיק סוכר וניל
tsp=3.1 : dry yeast|yeast|instant yeast|שמרים|שמרים יבשים|שמרית
piece=7 : packet of yeast|sachet of yeast|envelope of yeast|מעטפת שמרים|מעטפת שמרים יבשים
piece=50 : yeast cube|cube of yeast|קוביית שמרים|קוביות שמרים
tbsp=5  : nutritional yeast|brewer's yeast|שמרי בירה|שמרים תזונתיים
tsp=3   : cream of tartar|קרם טרטר
tsp=3.1 : gelatin|gelatin powder|ג'לטין|אבקת ג'לטין
tsp=3   : xanthan gum|xanthan|קסנטן גאם|קסנטן
tsp=6   : salt|table salt|fine salt|fine sea salt|מלח|מלח שולחן|מלח דק|מלח ים דק
tsp=5.6 : sea salt|coarse salt|rock salt|מלח ים|מלח גס
tsp=3.8 : kosher salt|מלח כשר
tsp=2.8 : diamond crystal kosher salt|diamond crystal salt|diamond crystal|מלח דיאמונד קריסטל
tsp=4.8 : morton kosher salt|morton coarse kosher salt|מלח מורטון
tsp=3   : flaky salt|flaky sea salt|sea salt flakes|salt flakes|maldon|maldon salt|פתיתי מלח|פתיתי מלח ים|מלח מלדון
tsp=4   : *soup powder|*stock powder|*bouillon powder|*bouillon granules|*אבקת מרק
tbsp=7.5 : onion soup mix|onion soup powder|אבקת מרק בצל
"""

    // USDA. Sumac: USDA later release. Blends (garam masala, baharat, hawaij, za'atar ...): from their parts.
    private const val SPICES = """
tsp=2.3 : black pepper|pepper|ground pepper|pepper powder|פלפל שחור|פלפל
tsp=2.9 : peppercorns|black peppercorns|גרגירי פלפל|גרגירי פלפל שחור|פלפל שחור שלם
tsp=2.4 : white pepper|פלפל לבן
tsp=2.3 : paprika|paprika powder|פפריקה|אבקת פפריקה
tsp=1.8 : cayenne|cayenne pepper|ground red pepper|פלפל קאיין|קאיין|שאטה
tsp=1.8 : chili flakes|red pepper flakes|crushed red pepper|crushed chili|פתיתי צ'ילי|צ'ילי גרוס
tsp=2.7 : chili powder|ground chili|אבקת צ'ילי|צ'ילי טחון
tsp=2.1 : cumin|cumin powder|cumin seeds|כמון|אבקת כמון|זרעי כמון|גרעיני כמון
tsp=3   : turmeric|turmeric powder|כורכום|אבקת כורכום
tsp=2.6 : cinnamon|cinnamon powder|קינמון|אבקת קינמון
tsp=1.8 : ground ginger|dried ginger|ginger powder|ג'ינג'ר טחון|ג'ינג'ר יבש|אבקת ג'ינג'ר
tsp=1.8 : ground coriander|coriander|coriander seeds|coriander powder|כוסברה טחונה|זרעי כוסברה|גרעיני כוסברה
tsp=2.2 : nutmeg|אגוז מוסקט|מוסקט
tsp=1.7 : mace|מייס
tsp=2   : cardamom|cardamom powder|הל|אבקת הל
tsp=2.1 : cloves|clove powder|ציפורן|מסמרי ציפורן
tsp=1.9 : allspice|פלפל אנגלי
tsp=2   : fennel seeds|זרעי שומר|גרעיני שומר
tsp=2.1 : caraway seeds|caraway|קימל|זרעי קימל|כרוויה
tsp=2.1 : anise seeds|anise|aniseed|אניס|זרעי אניס
tsp=2   : celery seeds|זרעי סלרי
tsp=3.3 : mustard seeds|זרעי חרדל|גרגירי חרדל
tsp=3.7 : fenugreek|fenugreek seeds|חילבה|זרעי חילבה
tsp=2   : mustard powder|ground mustard|dry mustard|אבקת חרדל|חרדל יבש
tsp=3.1 : garlic powder|ground garlic|granulated garlic|dried garlic|garlic granules|אבקת שום|שום גבישי
tsp=2.4 : onion powder|ground onion|granulated onion|onion granules|אבקת בצל|בצל גבישי
tbsp=5  : dried onion|onion flakes|בצל מיובש|פתיתי בצל
tsp=2   : curry powder|curry|קארי|אבקת קארי
tsp=2   : garam masala|גרם מסאלה|גראם מסאלה|גאראם מסאלה
tsp=2   : baharat|בהרט / ras el hanout|ראס אל חנות
tsp=2.4 : hawaij|חוואיג'|חווייג'|חוויאג'
tsp=1.8 : za'atar|זעתר
tsp=2.7 : sumac|סומק
tsp=0.7 : saffron|זעפרן
tsp=1.7 : pumpkin pie spice|pumpkin spice|apple pie spice|mixed spice|תבלין פאי דלעת / five spice|five spice powder|חמישה תבלינים|אבקת חמישה תבלינים
tsp=2.8 : taco seasoning|fajita seasoning|תבלין טאקו / cajun seasoning|תבלין קייג'ון
tsp=1   : oregano|oregano leaves|אורגנו
tsp=0.9 : thyme|thyme leaves|טימין|תימין|קורנית
tsp=1.2 : rosemary|רוזמרין
tsp=0.7 : fresh rosemary|rosemary leaves|רוזמרין טרי|עלי רוזמרין
tsp=0.7 : sage|מרווה
tsp=0.6 : marjoram|מיורן
tsp=0.6 : tarragon|טרגון
tsp=0.7 : dried basil|בזיליקום יבש
tsp=0.5 : dried parsley|parsley flakes|פטרוזיליה יבשה
tbsp=0.2 : dried chives|עירית יבשה
tsp=0.5 : dried mint|נענע יבשה
tsp=0.6 : dried cilantro|כוסברה יבשה
tsp=1   : italian seasoning|mixed herbs|dried herbs|herbes de provence|תבלין איטלקי|עשבי תיבול יבשים
piece=0.2 : bay leaf|bay|עלה דפנה|עלי דפנה
"""

    // USDA. It weighs only loose cilantro and peppermint leaves; chopped they are taken to be like chopped basil and chives.
    private const val HERBS = """
cup=60  : parsley|parsley leaves|פטרוזיליה|עלי פטרוזיליה
cup=16  : cilantro|cilantro leaves|fresh coriander|coriander leaves|כוסברה|עלי כוסברה
cup=45  : chopped cilantro|chopped cilantro leaves|chopped coriander|chopped coriander leaves|כוסברה קצוצה
cup=24  : basil|בזיליקום
cup=24 piece=0.5 : basil leaf|עלה בזיליקום|עלי בזיליקום
cup=42  : chopped basil|chopped basil leaves|בזיליקום קצוץ
cup=26  : mint|mint leaves|נענע|עלי נענע
cup=45  : chopped mint|chopped mint leaves|נענע קצוצה
cup=48  : dill|dill weed|שמיר
cup=48  : chives|עירית
cup=20  : arugula|rocket|רוקט|ארוגולה
cup=67  : lemongrass|עשב לימון|למון גראס
tsp=2   : ginger|ginger root|ג'ינג'ר|שורש ג'ינג'ר
cup=184 : candied ginger|crystallized ginger|ג'ינג'ר מסוכר
"""

    // USDA. Mirin: Japanese food tables. Instant coffee: 1 to 1.8 g. Espresso powder: King Arthur.
    private const val DRINKS = """
cup=236.6 : *water|club soda|seltzer|*מים|*מי|מי סודה|=סודה
cup=248 : *juice|*nectar|apple cider|*מיץ|*נקטר
cup=244 : lemon juice|מיץ לימון|לימון סחוט / lime juice|מיץ ליים
cup=240 : *stock|*broth|*ציר
cup=236 : *wine|*יין / sherry|יין שרי / port|יין פורט / marsala|מרסלה / vermouth|ורמוט / sake|סאקה / champagne|prosecco|שמפניה|פרוסקו
cup=288 : mirin|מירין
cup=238 : *beer|lager|stout|*בירה
cup=222 : vodka|וודקה / rum|רום / whiskey|bourbon|ויסקי / brandy|cognac|ברנדי|קוניאק / gin|ג'ין / tequila|טקילה / arak|ערק
cup=255 : *liqueur|*ליקר / amaretto|אמרטו / triple sec|cointreau|קואנטרו / limoncello|לימונצ'לו
cup=278 : kahlua|coffee liqueur|קלואה|ליקר קפה
cup=246 : cola|coke|coca cola|קולה|קוקה קולה / sprite|ספרייט / ginger ale|ג'ינג'ר אייל / lemonade|לימונדה
cup=237 : brewed coffee|strong coffee|espresso|אספרסו|קפה פילטר
tsp=1.5 : instant coffee|instant coffee granules|קפה נמס|נס קפה
tbsp=7  : espresso powder|instant espresso powder|instant espresso|אבקת אספרסו
tbsp=5  : ground coffee|coffee grounds|קפה טחון|קפה טורקי
cup=85  : coffee beans|פולי קפה
tsp=2   : matcha|matcha powder|מאצ'ה|אבקת מאצ'ה
cup=237 : brewed tea|strong tea|hot tea|תה חזק|תה חם
cup=246 : whey|מי גבינה
cup=240 : aquafaba|אקוופאבה|מי חומוס
"""

    // USDA. Soy sauce 16 g per tablespoon there (tamari 18). Sriracha: label 5, USDA 6.5. Chili pastes: as water.
    private const val SAUCES = """
cup=238 : *vinegar|*חומץ
cup=255 : balsamic vinegar|balsamic|חומץ בלסמי|=בלסמי
cup=255 : soy sauce|soy|tamari|רוטב סויה|סויה|טמארי
tbsp=18 : fish sauce|רוטב דגים
tbsp=18 : oyster sauce|רוטב צדפות
tbsp=18 : teriyaki sauce|teriyaki|רוטב טריאקי|טריאקי
tbsp=16 : hoisin sauce|hoisin|רוטב הויסין|הויסין
tbsp=17 : worcestershire sauce|worcestershire|רוטב ווסטרשייר|ווסטרשייר
tsp=4.7 : hot sauce|tabasco|tabasco sauce|רוטב חריף|טבסקו
tsp=5.5 : sriracha|sriracha sauce|סריראצ'ה
cup=280 : sweet chili sauce|chili sauce|רוטב צ'ילי מתוק|רוטב צ'ילי|צ'ילי מתוק
tsp=5   : harissa|חריסה|אריסה / schug|zhug|סחוג / amba|עמבה / curry paste|משחת קארי
tbsp=17 : ketchup|קטשופ
cup=249 : mustard|חרדל
tbsp=17 : barbecue sauce|bbq sauce|רוטב ברביקיו
tsp=5   : horseradish|חזרת / wasabi|וואסאבי
cup=275 : miso|miso paste|מיסו
cup=245 : *pesto|*פסטו
cup=260 : salsa|סלסה
cup=245 : *soup|=מרק
cup=250 : bechamel|white sauce|רוטב בשמל|בשמל
cup=280 : cranberry sauce|רוטב חמוציות
cup=262 : tomato paste|tomato concentrate|רסק עגבניות|רסק
cup=250 : tomato puree|passata|strained tomatoes|pureed tomatoes|מחית עגבניות|פסאטה
cup=245 : tomato sauce|pasta sauce|spaghetti sauce|pizza sauce|marinara|marinara sauce|רוטב עגבניות|רוטב לפסטה|רוטב פיצה
cup=208 : vanilla extract|vanilla|*extract|*essence|*תמצית|וניל
tsp=6   : yeast extract|marmite|מרמייט
"""

    // USDA, raw and chopped unless the name says otherwise; medium-sized pieces, without peel where it is peeled off.
    // Garlic clove: 3 g there, usually 4 to 5. Sun-dried tomatoes: 54 dry, 110 in oil, 170 at King Arthur.
    // Frozen mixed vegetables: as frozen peas and corn. No piece weight where sizes differ too much (cucumbers, sweet potatoes).
    private const val VEGETABLES = """
cup=160 piece=110 : onion|בצל
cup=115 piece=110 : sliced onion|בצל פרוס
cup=100 piece=15 : green onion|scallion|spring onion|בצל ירוק
cup=160 : shallot|שאלוט|בצל שאלוט|בצלצלי שאלוט
cup=56  : crispy fried onions|crispy onions|french fried onions|בצל מטוגן פריך
cup=89 piece=89 : leek|כרישה
cup=136 piece=4 : garlic|garlic clove|clove garlic|שום|שן שום|שיני שום
piece=45 : head of garlic|garlic bulb|ראש שום|ראשי שום
cup=180 piece=123 : tomato|עגבנייה
cup=149 piece=17 : cherry tomato|grape tomato|עגבניות שרי|עגבניית שרי
cup=180 piece=62 : plum tomato|roma tomato|עגבניות רומא|עגבניית רומא|עגבניות רומה|עגבניית רומה
cup=242 piece=123 : crushed tomatoes|canned tomatoes|stewed tomatoes|grated tomatoes|עגבניות מרוסקות|עגבניות משומרות|עגבניות מגורדות
cup=110 : sun-dried tomatoes|sundried tomatoes|dried tomatoes|עגבניות מיובשות
cup=128 piece=61 : carrot|גזר
cup=110 piece=61 : grated carrot|גזר מגורד
cup=156 piece=61 : cooked carrots|גזר מבושל
cup=230 piece=61 : mashed carrot|cooked mashed carrot|גזר מעוך
piece=10 : baby carrot|גזר גמדי
cup=101 piece=40 : celery|celery stalk|celery stick|celery rib|סלרי|גבעול סלרי|גבעולי סלרי
cup=150 piece=40 : cooked celery|סלרי מבושל
cup=156 : celeriac|celery root|שורש סלרי|ראש סלרי
cup=150 piece=180 : potato|תפוח אדמה|תפוחי אדמה
cup=210 piece=180 : mashed potatoes|פירה|תפוחי אדמה מעוכים
cup=150 : baby potatoes|new potatoes|small potatoes|תפוחי אדמה קטנים|תפוחי אדמה בייבי
cup=70  : potato flakes|instant mashed potatoes|פתיתי תפוחי אדמה|אבקת פירה
cup=133 : sweet potato|yam|בטטה
cup=200 : cooked sweet potato|בטטה מבושלת
cup=250 : mashed sweet potato|cooked mashed sweet potato|מחית בטטה|פירה בטטה|בטטה מעוכה
cup=119 : cucumber|מלפפון
cup=149 piece=119 : bell pepper|sweet pepper|red pepper|green pepper|yellow pepper|orange pepper|orange bell pepper|capsicum|chopped pepper|roasted pepper|פלפל אדום|פלפל ירוק|פלפל צהוב|פלפל כתום|פלפל מתוק|פלפל קלוי|גמבה
cup=92 piece=119 : sliced bell pepper|sliced pepper|sliced red pepper|sliced green pepper|פלפל אדום פרוס|פלפל ירוק פרוס
cup=150 : chili pepper|chili|hot pepper|serrano pepper|habanero pepper|poblano pepper|פלפל חריף|פלפל ירוק חריף|פלפל אדום חריף|פלפל צ'ילי|צ'ילי
cup=90 piece=14 : jalapeno|jalapeno pepper|jalapeno chili|jalapeno chili pepper|חלפיניו
cup=37  : dried chili|צ'ילי יבש|פלפל חריף יבש
cup=82 piece=450 : eggplant|aubergine|חציל
cup=99 piece=450 : cooked eggplant|חציל מבושל
cup=124 piece=196 : zucchini|courgette|קישוא|זוקיני
cup=180 piece=196 : cooked zucchini|קישוא מבושל
cup=116 : pumpkin|squash|דלעת|דלעת ערמונים
cup=140 : butternut squash|=butternut|דלורית
cup=205 : cooked squash|cooked butternut squash|דלורית מבושלת
cup=245 : pumpkin puree|canned pumpkin|mashed pumpkin|מחית דלעת
cup=89 piece=900 : cabbage|כרוב
cup=70 piece=900 : shredded cabbage|sliced cabbage|כרוב מגורד|כרוב פרוס
cup=150 piece=900 : cooked cabbage|כרוב מבושל
cup=142 : sauerkraut|כרוב כבוש
cup=150 : kimchi|קימצ'י
cup=107 piece=588 : cauliflower|כרובית
cup=124 piece=588 : cooked cauliflower|כרובית מבושלת
cup=100 : cauliflower florets|פרחי כרובית
cup=91  : broccoli|broccoli florets|ברוקולי|פרחי ברוקולי
cup=156 : cooked broccoli|frozen broccoli|ברוקולי מבושל|ברוקולי קפוא
cup=88 piece=19 : brussels sprouts|כרוב ניצנים
cup=156 piece=19 : cooked brussels sprouts|כרוב ניצנים מבושל
cup=30  : spinach|spinach leaves|תרד|עלי תרד
cup=180 : cooked spinach|תרד מבושל
cup=156 : frozen spinach|תרד קפוא
cup=36  : swiss chard|chard|מנגולד|עלי מנגולד
cup=175 : cooked chard|cooked swiss chard|מנגולד מבושל
cup=50  : lettuce|romaine|salad greens|חסה|עלי חסה
cup=70 piece=18 : mushroom|button mushroom|champignon|chestnut mushroom|פטריות|שמפיניון
cup=156 piece=18 : cooked mushrooms|פטריות מבושלות
cup=28  : dried mushrooms|פטריות מיובשות
cup=86 piece=84 : portobello mushroom|portobello|פורטובלו
cup=154 : corn|sweetcorn|corn kernels|תירס|גרעיני תירס|גרגירי תירס
cup=164 : canned corn|תירס משומר
cup=256 : creamed corn|cream style corn|תירס מוקרם
piece=100 : ear of corn|corn cob|קלח תירס|קלחי תירס
cup=100 : green beans|string beans|french beans|runner beans|wax beans|haricots verts|שעועית ירוקה
cup=124 : cooked green beans|שעועית ירוקה מבושלת
cup=100 : okra|במיה
cup=136 piece=82 : beet|beetroot|סלק
cup=170 piece=82 : cooked beets|סלק מבושל
cup=116 : radish|צנונית|צנוניות / daikon|צנון|דייקון
cup=130 piece=122 : turnip|לפת
cup=133 : parsnip|גזר לבן / parsley root|שורש פטרוזיליה
cup=135 : kohlrabi|קולרבי
cup=87 piece=234 : fennel|fennel bulb|שומר
cup=134 piece=16 : asparagus|asparagus spear|אספרגוס
cup=180 piece=16 : cooked asparagus|אספרגוס מבושל
piece=128 : artichoke|ארטישוק
cup=150 : jerusalem artichoke|sunchoke|ארטישוק ירושלמי
cup=168 : artichoke hearts|artichoke bottoms|לבבות ארטישוק|תחתיות ארטישוק
cup=146 : hearts of palm|לבבות דקל|לב דקל
cup=150 piece=150 : avocado|אבוקדו
cup=230 piece=150 : mashed avocado|אבוקדו מעוך
cup=230 : guacamole|גוואקמולי
cup=135 piece=4 : olive|זיתים
tbsp=8.6 : capers|צלפים
cup=150 : pickle|dill pickle|gherkin|pickled cucumber|מלפפון חמוץ|=חמוצים
piece=4 : grape leaf|vine leaf|עלי גפן|עלה גפן
cup=135 : mixed vegetables|frozen vegetables|ירקות מעורבים|ירקות קפואים
cup=160 : cooked vegetables|cooked mixed vegetables|cooked frozen vegetables|ירקות מבושלים / cooked okra|במיה מבושלת
"""

    // USDA. Lemon, orange and the like: without peel. Canned fruit: 250 with its syrup, 180 to 220 drained. Candied peel: 100
    // to 148 at King Arthur. Coconut: 53 (shredded, unsweetened) to 93. Date paste: a quarter water.
    private const val FRUIT = """
cup=125 piece=182 : apple|תפוח|תפוח עץ|תפוחי עץ
cup=244 : applesauce|apple puree|רסק תפוחים|רסק תפוחי עץ|מחית תפוחים
cup=86  : dried apples|תפוחים מיובשים
cup=150 piece=118 : banana|בננה
cup=225 piece=118 : mashed banana|banana puree|בננה מעוכה|בננות מרוסקות|מחית בננה
piece=84 : lemon|לימון
piece=67 : lime|ליים
tsp=2   : lemon zest|*zest|lemon peel|orange peel|lime peel|*גרידת|קליפת לימון|קליפת תפוז|קליפת ליים
cup=180 piece=131 : orange|תפוז
cup=195 piece=88 : tangerine|mandarin|mandarin orange|מנדרינה
cup=195 piece=74 : clementine|קלמנטינה
cup=230 piece=246 : grapefruit|אשכולית
cup=190 : pomelo|פומלה
cup=125 : candied orange peel|candied lemon peel|candied peel|mixed peel|קליפות תפוז מסוכרות|קליפות הדר מסוכרות
cup=150 piece=178 : pear|אגס
cup=154 piece=150 : peach|אפרסק
cup=143 piece=142 : nectarine|נקטרינה
cup=165 piece=66 : plum|שזיף
cup=160 piece=35 : apricot|משמש
cup=165 : mango|מנגו
cup=165 : pineapple|אננס
cup=246 : crushed pineapple|אננס מרוסק|אננס כתוש
cup=160 piece=12 : strawberry|תות|תות שדה|תותי שדה
cup=232 piece=12 : mashed strawberries|crushed strawberries|תותים מעוכים|תותים מרוסקים
cup=148 : blueberry|אוכמניות|אוכמנית
cup=123 : raspberry|פטל
cup=144 : blackberry|פטל שחור|אוסנה
cup=142 : mixed berries|berries|פירות יער
cup=155 : fruit|mixed fruit|פירות
cup=154 piece=8 : cherry|דובדבן
cup=200 piece=5 : candied cherries|maraschino cherries|glace cherries|דובדבנים מסוכרים|דובדבני קוקטייל
cup=145 : dried cherries|דובדבנים מיובשים
cup=100 : cranberry|חמוציות טריות|חמוציות קפואות
cup=120 : dried cranberries|craisins|חמוציות|חמוציות מיובשות
cup=151 piece=5 : grape|ענבים
cup=174 piece=282 : pomegranate|pomegranate seeds|pomegranate arils|רימון|גרגירי רימון|גרעיני רימון
piece=50 : fig|תאנה
cup=220 : canned fruit|fruit cocktail|שימורי פירות / canned peaches|אפרסקים משומרים / canned pears|אגסים משומרים / canned apricots|משמשים משומרים / canned plums|שזיפים משומרים / canned cherries|דובדבנים משומרים
cup=149 : dried figs|תאנים מיובשות|דבלים
cup=147 : date|תמר
cup=147 piece=24 : medjool date|medjool|תמר מג'הול|תמרי מג'הול|מג'הול
cup=300 : date paste|date spread|ממרח תמרים|מחית תמרים
cup=149 : raisins|sultanas|צימוקים
cup=144 : currants|דמדמניות מיובשות|צימוקי קורינט
cup=174 piece=9.5 : prunes|dried plums|שזיפים מיובשים
cup=130 : dried apricots|משמשים מיובשים|משמש מיובש
cup=145 : dried fruit|פירות יבשים|פירות מיובשים
cup=180 piece=69 : kiwi|kiwifruit|קיווי
cup=165 : melon|cantaloupe|honeydew|מלון
cup=152 : watermelon|אבטיח
cup=145 : papaya|פפאיה
cup=236 piece=18 : passion fruit|פסיפלורה
piece=168 : persimmon|אפרסמון
cup=165 piece=55 : guava|גויאבה
cup=190 piece=9.6 : lychee|ליצ'י
cup=122 : rhubarb|ריבס
cup=85  : coconut|desiccated coconut|coconut flakes|flaked coconut|קוקוס|קוקוס טחון|פתיתי קוקוס
cup=60  : coconut chips|large coconut flakes|שבבי קוקוס
cup=237 : *puree|*מחית
"""

    // USDA. Raw chicken breast: 272 there, most recipes mean 170 to 225. Tuna: 146 in oil, 154 in water. Matzo: 28 there, Israeli 33.
    private const val MEAT_AND_PIECES = """
piece=200 : chicken breast|חזה עוף
cup=140 : cooked chicken|shredded chicken|diced chicken|עוף מבושל|עוף מפורק
cup=227 : ground beef|ground meat|minced beef|minced meat|*mince|ground chicken|ground turkey|ground lamb|ground pork|בשר טחון|בשר בקר טחון|עוף טחון|הודו טחון
cup=140 : ham|שינקה
piece=28 : bacon|slice of bacon|bacon strip|בייקון|פרוסת בייקון|פרוסות בייקון
piece=50 : hot dog|frankfurter|נקניקייה
cup=150 : tuna|טונה
piece=4 : anchovy|anchovy fillet|אנשובי|פילה אנשובי
piece=30 : slice of bread|slice bread|slice of toast|פרוסת לחם|פרוסות לחם
piece=49 : flour tortilla|tortilla|טורטייה
piece=26 : corn tortilla|טורטיית תירס|טורטיות תירס
piece=30 : matzo|matzah|מצה|מצות
piece=15 : graham cracker|קרקר גרהם / digestive biscuit|ביסקוויט דיג'סטיב
piece=8 : petit beurre|פתי בר
piece=12 : oreo|אוראו
"""

    val entries: List<Entry> = listOf(
        FLOURS, GRAINS, LEGUMES, NUTS_AND_SEEDS, SWEET, DAIRY, FATS, LEAVENERS_AND_SALTS, SPICES, HERBS, DRINKS, SAUCES,
        VEGETABLES, FRUIT, MEAT_AND_PIECES,
    ).flatMap { it.trim().split('\n') }.flatMap(::parse)

    private fun parse(line: String): List<Entry> {
        val (weights, ingredients) = line.split(" : ")
        val grams = weights.trim().split(' ').associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
        val density = measuresInMl.firstNotNullOfOrNull { (measure, ml) -> grams[measure]?.let { it / ml } }
        return ingredients.split(" / ").map { ingredient ->
            val names = ingredient.split('|')
            Entry(names, IngredientFact(names.first().trimStart('*', '='), density, grams["piece"]))
        }
    }
}

/** The words `Pantry` has to understand besides the names in [PantryTable]. Regular plural and feminine forms are understood without being listed. */
internal object PantryWords {
    /** Words that say how much, how good or how prepared, but not what it is. Regular ones like "peeled", "finely" or "boneless" are not listed. */
    const val PREPARATION = """
a an the some any more extra other another each every additional about around approx approximate optional amount bit
rest remaining leftover few half quarter heaping level scant generous kind type style brand size well twice lengthwise crosswise
fresh raw ripe unripe young natural organic pure real good best quality plain regular normal favorite homemade store bought
large big medium small little tiny jumbo thin thick fine coarse smooth soft hard firm crisp crispy crunchy
hot cold warm cool lukewarm tepid boiling simmering room temperature frozen
ground beaten cut torn broken whole full low high light lite lean skim fat nonfat free virgin
cup tablespoon tbsp teaspoon tsp gram kg ounce oz pound lb liter ml pinch dash
כוס כוסות כף כפות כפית כפיות גרם קילו ליטר קורט קמצוץ מלוא גדוש שטוח מחוק
של קצת מעט עוד חצי רבע שאר יתרת כל כמה בערך אחד אחת שני שתי שלוש שלושה ארבע ארבעה
טרי טרייה טריים קר קרה קרים קרות חם חמה חמים חמות פושר פושרת פושרים רותח רותחת רותחים קפוא
גדול קטן בינוני בינונית בינוניים שלם בשל רגיל טבעי אורגני איכותי
דק דקה דקים דקות גס גסה גסים גסות רך רכה רכים רכות פריך
קצוץ טחון פרוס חתוך קלוף כתוש גרוס סחוט מושרה קלוי צלוי אפוי מטוגן יבש מעוך מבושל מגורד מרוסק מוקצף מומס
מותך מרוכך מנופה מסונן מופשר מקולף מגולען מפורר מסוכר מזוקק מוכן
"""

    /** What follows these words is no longer the name: "butter at room temperature", "oil for frying", "milk or cream". */
    const val NAME_ENDS = """
for to with without at in into from on onto over until till as per or if when while then plus not no by such like that which
עם בלי או לפי עד בתוך מתוך על לא כדי כמו עבור בשביל אם ועוד
"""

    /** `word = basic form` where the rules for plural and gender fail. "חלבה" is halva and not a form of "חלב", milk. */
    const val IRREGULAR = """
leaves = leaf
halves = half
flowers = flowers
פירות = פרי
חלבה = חלבה
חומצה = חומצה
גינה = גינה
רומה = רומה
"""

    /**
     * `usual word = other words for the same, other spellings, common misspellings`. As far as weight goes, canned food is cooked food,
     * and minced herbs are chopped herbs (but chopped meat is not minced meat).
     */
    const val SAME = """
cooked = canned|tinned|boiled|steamed|precooked
chopped = diced|cubed
minced chopped = minced
grated = shredded
ground = powdered|milled
dried = dry|dehydrated
mashed = pureed
whole wheat = wholewheat|wholemeal|wholegrain
chili = chilli|chile|chilies|chillies|chilly
yogurt = yoghurt|yogourt|yougurt|yogert|yogart
syrup = sirup
crumb = crum
baking = backing
sugar = suger|shugar
flour = flouer
butter = buter
vinegar = vinager|vineger
cinnamon = cinamon|cinammon|cinnamin
turmeric = tumeric|termeric
coriander = corriander
cumin = cummin
paprika = paprica
parsley = parsely
cardamom = cardamon
cayenne = cayene|cayanne
parmesan = parmesean|parmasan|parmasean
mozzarella = mozarella|mozzarela
cheddar = chedder|chedar
ricotta = ricota|riccota
mascarpone = marscapone
mayonnaise = mayonaise
margarine = margerine|margarin
gelatin = gelatine
chocolate = choclate|chocolat
vanilla = vanila|vannila
garlic = galic|garlick
onion = oinion|onoin
tomato = tomatoe
potato = potatoe
carrot = carot
celery = celary
broccoli = brocoli|brocolli
zucchini = zuchini|zuccini
pumpkin = pumkin
spinach = spinich
avocado = avacado
jalapeno = jalepeno
banana = bananna|bannana
raspberry = rasberry
hazelnut = hazlenut
pistachio = pistacio
walnut = wallnut
chickpea = chikpea
hummus = humus|houmous|hommus|hummous
tahini = tahina|tehina|techina|tehini
labneh = labaneh|labane|labne
bulgur = bulghur|burghul|bulgar|burgul
quinoa = quinua
balsamic = balsalmic
ketchup = catsup|catchup
whiskey = whisky
worcestershire = worcester|worchestershire
sriracha = siracha
yeast = yest
tabasco = tobasco
zaatar = zatar
hawaij = hawayej
מבושל = משומר|מאודה
מגורד = מגורר
יבש = מיובש
קלוי = קלויים
שיבולת = שבולת
קינמון = קנמון
פטריות = פיטריות
בורגול = בולגור
תפוחי אדמה = תפוא
בזיליקום = בזיל
אורגנו = אוריגנו
ברוקולי = ברוקלי
פקאן = פיקאן
קשיו = קאשיו
סילאן = סילן
קארי = קרי
מוצרלה = מוצרלא|מוזרלה
קורנפלור = קורנפלאור
גלטין = זלטין
גינגר = זנגביל
"""
}
