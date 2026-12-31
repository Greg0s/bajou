package fr.bajou.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import fr.bajou.app.R
import fr.bajou.core.triage.Cheeks

/** Written by `layersW.py` and `packW.py`, with the pictures `room_*`. Positions are in pixels of the empty room. */

internal val dayRoom = RoomArt(
    R.drawable.room_day, 1360f, 3050f, top = 448f, bottom = 1716f,
    outside = Outside(Layer(R.drawable.room_day_sky, 172f, 552f), Layer(R.drawable.room_day_hills, 172f, 858f), listOf(R.drawable.room_day_cloud_0, R.drawable.room_day_cloud_1), Rect(242.9f, 621.6f, 592.7f, 1053.5f)),
    curtains = listOf(Rect(134.5f, 573.3f, 256.2f, 1163.9f), Rect(582.5f, 573.6f, 688.8f, 1169.7f)), plant = Layer(R.drawable.room_day_plant, 0f, 903f),
    books = listOf(
        Layer(R.drawable.room_day_book_0, 715f, 593f, shade = Layer(R.drawable.room_day_book_0_shade, 684f, 584f)),
        Layer(R.drawable.room_day_book_1, 734f, 596f, shade = Layer(R.drawable.room_day_book_1_shade, 732f, 594f)),
        Layer(R.drawable.room_day_book_2, 756f, 592f, shade = Layer(R.drawable.room_day_book_2_shade, 746f, 582f)),
        Layer(R.drawable.room_day_book_3, 775f, 594f, shade = Layer(R.drawable.room_day_book_3_shade, 772f, 592f)),
        Layer(R.drawable.room_day_book_4, 792f, 586f, shade = Layer(R.drawable.room_day_book_4_shade, 764f, 586f)),
        Layer(R.drawable.room_day_book_5, 812f, 601f, shade = Layer(R.drawable.room_day_book_5_shade, 810f, 598f)),
        Layer(R.drawable.room_day_book_6, 827f, 586f, shade = Layer(R.drawable.room_day_book_6_shade, 812f, 582f)),
        Layer(R.drawable.room_day_book_7, 843f, 608f, shade = Layer(R.drawable.room_day_book_7_shade, 828f, 604f)),
        Layer(R.drawable.room_day_book_8, 864f, 581f, shade = Layer(R.drawable.room_day_book_8_shade, 842f, 580f)),
        Layer(R.drawable.room_day_book_9, 886f, 592f, shade = Layer(R.drawable.room_day_book_9_shade, 884f, 590f)),
        Layer(R.drawable.room_day_book_10, 906f, 609f, shade = Layer(R.drawable.room_day_book_10_shade, 904f, 606f)),
        Layer(R.drawable.room_day_book_11, 922f, 608f, shade = Layer(R.drawable.room_day_book_11_shade, 920f, 608f)),
        Layer(R.drawable.room_day_book_12, 941f, 602f, shade = Layer(R.drawable.room_day_book_12_shade, 924f, 602f)),
        Layer(R.drawable.room_day_book_13, 957f, 596f, shade = Layer(R.drawable.room_day_book_13_shade, 940f, 596f)),
    ),
    boxes = listOf(
        Layer(R.drawable.room_day_box_0, 58f, 1298f, shade = Layer(R.drawable.room_day_box_0_shade, 2f, 1206f)),
        Layer(R.drawable.room_day_box_1, 333f, 1285f, shade = Layer(R.drawable.room_day_box_1_shade, 214f, 1166f), front = Layer(R.drawable.room_day_box_1_front, 338f, 1401f)),
        Layer(R.drawable.room_day_box_2, 1057f, 1337f, shade = Layer(R.drawable.room_day_box_2_shade, 936f, 1282f), front = Layer(R.drawable.room_day_box_2_front, 1057f, 1512f)),
        Layer(R.drawable.room_day_box_3, 62f, 1175f, shade = Layer(R.drawable.room_day_box_3_shade, 2f, 1066f)),
        Layer(R.drawable.room_day_box_4, 369f, 1190f, shade = Layer(R.drawable.room_day_box_4_shade, 260f, 1080f)),
        Layer(R.drawable.room_day_box_5, 801f, 1130f, shade = Layer(R.drawable.room_day_box_5_shade, 726f, 1100f)),
        Layer(R.drawable.room_day_box_6, 91f, 1076f, shade = Layer(R.drawable.room_day_box_6_shade, 2f, 972f)),
    ),
    photos = listOf(
        Layer(R.drawable.room_day_photo_0, 265f, 1533f, shade = Layer(R.drawable.room_day_photo_0_shade, 260f, 1538f)),
        Layer(R.drawable.room_day_photo_1, 293f, 1565f, shade = Layer(R.drawable.room_day_photo_1_shade, 292f, 1566f)),
        Layer(R.drawable.room_day_photo_2, 876f, 1541f, shade = Layer(R.drawable.room_day_photo_2_shade, 874f, 1546f)),
        Layer(R.drawable.room_day_photo_3, 787f, 1576f, shade = Layer(R.drawable.room_day_photo_3_shade, 778f, 1582f)),
        Layer(R.drawable.room_day_photo_4, 205f, 1491f, shade = Layer(R.drawable.room_day_photo_4_shade, 168f, 1508f)),
        Layer(R.drawable.room_day_photo_5, 933f, 1492f, shade = Layer(R.drawable.room_day_photo_5_shade, 944f, 1504f)),
        Layer(R.drawable.room_day_photo_6, 463f, 1585f, shade = Layer(R.drawable.room_day_photo_6_shade, 414f, 1598f)),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_day_frame_0, 651f, 788f), floatArrayOf(678.8f, 813.6f, 806.1f, 814.3f, 804.7f, 980.9f, 678.8f, 979.7f)),
        FrameLayer(Layer(R.drawable.room_day_frame_1, 841f, 790f), floatArrayOf(859.6f, 804.8f, 963.1f, 805.4f, 960.6f, 940.4f, 858f, 939.5f)),
        FrameLayer(Layer(R.drawable.room_day_frame_2, 979f, 827f), floatArrayOf(1003.7f, 851.1f, 1095.1f, 851.7f, 1091.8f, 970.1f, 1001.2f, 969.2f)),
    ),
    bajou = mapOf(
        Cheeks.Full to BajouArt(
            R.drawable.room_day_bajou_full_rest, R.drawable.room_day_bajou_full_blink, R.drawable.room_day_bajou_full_joy, 422f, 1063f, 0.07f,
            Relief(16, 18, "BBBBBCCCCCCBBBBBBBBBBBCCCCCCBBBBBBBBBBBCCCCCCBBBBBBBBBBBDEEEEEDBBBBBDDDDDEEEEEEECCCCCDDDDDEEEEEEECCDDCDDDDDEFFFEEEDDDCCDDEEEEFFFFFEEEECCDDEEEEFFFFFEEEECCCCEEEDEEEEEDEEEDCCDDDDCDDDDDCDDCCCDDDDDCDDDDDCDDCCCDDDEEDGGGGGGDDDDDAAAAAFGGGGGGFDDDDAAAAAFGGGGGGGFEDDAAAAAFGGGGGFFEDDDAABBCCDDECCCCCCCCCCCCCCDDDCCCCCCCCCCCCCCDDDCCCCCCCC"),
            ears = listOf(Offset(143.6f, 50f), Offset(369.4f, 49f)),
            shade = Layer(R.drawable.room_day_bajou_full_shade, 304f, 950f),
        ),
        Cheeks.Half to BajouArt(
            R.drawable.room_day_bajou_half_rest, R.drawable.room_day_bajou_half_blink, R.drawable.room_day_bajou_half_joy, 462f, 1080f, 0.05f,
            Relief(16, 18, "BBBBBBCCCCCBBBBBBBBBBBBCCCCCBBBBBBBBBBBBCCCCCBBBBBBCCCCCDDDEDDDDBBBBCDDDDEEEEEEEEDDCCCCDDDEEEEEEEEDCCCCCCDDEEEEEEEEDCCCDDDDDEEEEEEEEDDDDDDDDDEEEEEEEEDDDDDDDDDDEEEEEDDDDDDDDDDDCGGGGGCCDDDDDDDDDCGGGGGCCDDDDEEEEEEGGGGGEEEEEEBBBBBGGGGGGGGFEEEBBBBBGGGGGGGGGGGGBBBBBGGGGGGGGGGGGBBBBCEGGGGGEDDDDDDDDDDDCCDCCDDDDDDDDDDDDCCDCCDDDDDD"),
            ears = listOf(Offset(107.8f, 48f), Offset(325.3f, 47f)),
            shade = Layer(R.drawable.room_day_bajou_half_shade, 346f, 964f),
        ),
    ),
)

internal val eveningRoom = RoomArt(
    R.drawable.room_evening, 1360f, 3050f, top = 448f, bottom = 1716f,
    outside = Outside(Layer(R.drawable.room_evening_sky, 172f, 552f), Layer(R.drawable.room_evening_hills, 172f, 858f), listOf(R.drawable.room_evening_cloud_0, R.drawable.room_evening_cloud_1), Rect(242.9f, 621.6f, 592.7f, 1053.5f)),
    curtains = listOf(Rect(134.5f, 573.3f, 256.2f, 1163.9f), Rect(582.5f, 573.6f, 688.8f, 1169.7f)), plant = Layer(R.drawable.room_evening_plant, 0f, 903f),
    lights = Lights(bulbs = floatArrayOf(-18.6f, 463.3f, 47.8f, 492.4f, 113.8f, 510.3f, 179.2f, 510.3f, 244.4f, 492.1f, 309.5f, 462.7f, 376.3f, 492f, 442.9f, 510.1f, 509.3f, 510f, 575.7f, 491.8f, 642.5f, 462.1f, 709.6f, 491.6f, 776.8f, 509.8f, 844.1f, 509.8f, 912f, 491.4f, 980.4f, 461.5f, 1047.8f, 491.2f, 1115.6f, 509.6f, 1183.9f, 509.5f, 1253.2f, 491f, 1323.2f, 460.9f), lamp = Offset(1177.7f, 803.3f), mug = Offset(870.6f, 1195.5f)),
    books = listOf(
        Layer(R.drawable.room_evening_book_0, 715f, 593f, shade = Layer(R.drawable.room_evening_book_0_shade, 678f, 566f)),
        Layer(R.drawable.room_evening_book_1, 734f, 596f, shade = Layer(R.drawable.room_evening_book_1_shade, 730f, 594f)),
        Layer(R.drawable.room_evening_book_2, 756f, 592f, shade = Layer(R.drawable.room_evening_book_2_shade, 734f, 578f)),
        Layer(R.drawable.room_evening_book_3, 775f, 594f, shade = Layer(R.drawable.room_evening_book_3_shade, 758f, 584f)),
        Layer(R.drawable.room_evening_book_4, 792f, 586f, shade = Layer(R.drawable.room_evening_book_4_shade, 774f, 586f)),
        Layer(R.drawable.room_evening_book_5, 812f, 601f, shade = Layer(R.drawable.room_evening_book_5_shade, 792f, 594f)),
        Layer(R.drawable.room_evening_book_6, 827f, 586f, shade = Layer(R.drawable.room_evening_book_6_shade, 812f, 578f)),
        Layer(R.drawable.room_evening_book_7, 843f, 608f, shade = Layer(R.drawable.room_evening_book_7_shade, 828f, 600f)),
        Layer(R.drawable.room_evening_book_8, 864f, 581f, shade = Layer(R.drawable.room_evening_book_8_shade, 828f, 580f)),
        Layer(R.drawable.room_evening_book_9, 886f, 592f, shade = Layer(R.drawable.room_evening_book_9_shade, 882f, 578f)),
        Layer(R.drawable.room_evening_book_10, 906f, 609f, shade = Layer(R.drawable.room_evening_book_10_shade, 898f, 600f)),
        Layer(R.drawable.room_evening_book_11, 922f, 608f, shade = Layer(R.drawable.room_evening_book_11_shade, 908f, 604f)),
        Layer(R.drawable.room_evening_book_12, 941f, 602f, shade = Layer(R.drawable.room_evening_book_12_shade, 908f, 598f)),
        Layer(R.drawable.room_evening_book_13, 957f, 596f, shade = Layer(R.drawable.room_evening_book_13_shade, 944f, 592f)),
    ),
    boxes = listOf(
        Layer(R.drawable.room_evening_box_0, 58f, 1298f, shade = Layer(R.drawable.room_evening_box_0_shade, 2f, 1196f)),
        Layer(R.drawable.room_evening_box_1, 333f, 1285f, shade = Layer(R.drawable.room_evening_box_1_shade, 216f, 1168f), front = Layer(R.drawable.room_evening_box_1_front, 338f, 1401f)),
        Layer(R.drawable.room_evening_box_2, 1057f, 1337f, shade = Layer(R.drawable.room_evening_box_2_shade, 940f, 1338f), front = Layer(R.drawable.room_evening_box_2_front, 1057f, 1512f)),
    ),
    photos = listOf(
        Layer(R.drawable.room_evening_photo_0, 265f, 1533f, shade = Layer(R.drawable.room_evening_photo_0_shade, 264f, 1540f)),
        Layer(R.drawable.room_evening_photo_1, 293f, 1565f, shade = Layer(R.drawable.room_evening_photo_1_shade, 292f, 1566f)),
        Layer(R.drawable.room_evening_photo_2, 876f, 1541f, shade = Layer(R.drawable.room_evening_photo_2_shade, 880f, 1546f)),
        Layer(R.drawable.room_evening_photo_3, 787f, 1576f, shade = Layer(R.drawable.room_evening_photo_3_shade, 786f, 1582f)),
        Layer(R.drawable.room_evening_photo_4, 205f, 1491f, shade = Layer(R.drawable.room_evening_photo_4_shade, 194f, 1516f)),
        Layer(R.drawable.room_evening_photo_5, 933f, 1492f, shade = Layer(R.drawable.room_evening_photo_5_shade, 944f, 1500f)),
        Layer(R.drawable.room_evening_photo_6, 463f, 1585f, shade = Layer(R.drawable.room_evening_photo_6_shade, 442f, 1598f)),
    ),
    frames = listOf(
        FrameLayer(Layer(R.drawable.room_evening_frame_0, 630f, 783f), floatArrayOf(678.8f, 813.6f, 806.1f, 814.3f, 804.7f, 980.9f, 678.8f, 979.7f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_1, 845f, 786f), floatArrayOf(859.6f, 804.8f, 963.1f, 805.4f, 960.6f, 940.4f, 858f, 939.5f)),
        FrameLayer(Layer(R.drawable.room_evening_frame_2, 974f, 835f), floatArrayOf(1003.7f, 851.1f, 1095.1f, 851.7f, 1091.8f, 970.1f, 1001.2f, 969.2f)),
    ),
    bajou = mapOf(
        Cheeks.Light to BajouArt(
            R.drawable.room_evening_bajou_light_rest, R.drawable.room_evening_bajou_light_blink, R.drawable.room_evening_bajou_light_joy, 754f, 973f, -0.40f,
            Relief(16, 18, "<<<<<<<<=========<<<<<<<==========<<<<<<===========<<<<<<===========<<<<==>>>>>>>>===<<<<==>>>>>>>>===<<<<==>>>>>>>>===<<<<==>>>>>>>>===<<<<==>>>>>>>>===<<<<==>>>>>>=====<<<<==>>>>>>===========>>>>>>>>=======>>??????>><<<===>>>??????>><<<<<<<<<==>>==<<<<<<<<<<<==>>==<<<<<<<<<<<<=>>==<<<<<<<<<<<<<>>==<<<<<<<<<<<<<>>==<<<<<"),
            ears = listOf(Offset(73.5f, 33f), Offset(220.4f, 39.4f)), smiling = true,
            shade = Layer(R.drawable.room_evening_bajou_light_shade, 682f, 1030f),
        ),
        Cheeks.Half to BajouArt(
            R.drawable.room_evening_bajou_few_rest, R.drawable.room_evening_bajou_few_blink, R.drawable.room_evening_bajou_few_joy, 505f, 1122f, 0.08f,
            Relief(16, 18, "CCCCCCCCDCCCCCCCCCCCCCCCCDCCCCCCCCCCCCCCCCDCCCCCCCCCCCCEEEEEEEEECCCCDDEEFFFFFFFFFEEDDDDDEFFFFFFFFFEDDDDDDEFFFFFFFFFEDDDEEEEFFFFFFFFFEEEEEEEEFFFFFFFFFEEEEDDDEEEFFFFFEEEEEEDDEEEEEEFEEEEEEEEDEEEEEEEFEEEEEEEEFFFFFFGGGGGFFFFFFFFFFFFGGGGGFFFFFFBBBBHHGGGGGHHBBBBBBBBHHGGGGGHHBBBBCCDDEFGGGGGFEDDCCEEEEEEDDEDDEEEEEEEEEEEEDDEDDEEEEEE"),
            ears = listOf(Offset(91.4f, 44.7f), Offset(295.6f, 45.2f)),
            shade = Layer(R.drawable.room_evening_bajou_few_shade, 412f, 1082f),
        ),
    ),
)
